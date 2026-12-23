//! Serves one API in two content types with the `wirespec-serde` library, for the contract in `library.ws`.

/// The generated code, on the shared types of the library instead of its own `wirespec.rs`.
#[rustfmt::skip]
#[allow(warnings)]
mod generated_serde {
    pub mod client;
    pub mod endpoint;
    pub mod model;
    pub use wirespec_serde::wirespec;
}

use generated_serde::endpoint::{download_file, post_attachment, post_item, upload_file};
use generated_serde::model::{attachment::Attachment, item::Item, problem::Problem};
use wirespec_serde::wirespec::{RawRequest, RawResponse, WirespecError};
use wirespec_serde::{
    ContentTypeSerializationResolver, Format, Json, SerializationResolver, StandardFormat,
};

use download_file::DownloadFile;
use post_attachment::PostAttachment;
use post_item::PostItem;
use upload_file::UploadFile;

/// JSON, and JSON written backwards as a stand-in for a second format such as XML.
enum AppFormat {
    Json,
    Reversed,
}

impl Format for AppFormat {
    fn write<T: serde::Serialize>(&self, body: &T) -> Vec<u8> {
        match self {
            AppFormat::Json => Json.write(body),
            AppFormat::Reversed => reversed(&Json.write(body)),
        }
    }

    fn read<T: serde::de::DeserializeOwned>(&self, raw: &[u8]) -> Result<T, WirespecError> {
        match self {
            AppFormat::Json => Json.read(raw),
            AppFormat::Reversed => Json.read(&reversed(raw)),
        }
    }
}

const JSON: &str = "application/json";
const REVERSED: &str = "application/vnd.reversed";

fn reversed(bytes: &[u8]) -> Vec<u8> {
    bytes.iter().rev().copied().collect()
}

fn resolver() -> ContentTypeSerializationResolver<AppFormat> {
    ContentTypeSerializationResolver::new((JSON, AppFormat::Json))
        .with(REVERSED, AppFormat::Reversed)
}

fn with_headers(mut request: RawRequest, content_type: &str, accept: &str) -> RawRequest {
    for (name, value) in [("content-type", content_type), ("accept", accept)] {
        request.headers.insert(name.into(), vec![value.into()]);
    }
    request
}

fn item() -> Item {
    Item {
        item_name: "box".into(),
        size: 2,
    }
}

#[test]
fn a_body_is_read_by_content_type_and_written_by_accept() {
    let (json, resolver) = (br#"{"itemName":"box","size":2}"#, resolver());
    for (content_type, accept, sent, received) in [
        (JSON, REVERSED, json.to_vec(), reversed(json)),
        (REVERSED, JSON, reversed(json), json.to_vec()),
    ] {
        let request = PostItem::to_raw_request(&AppFormat::Json, post_item::Request::new(item()));
        let request = with_headers(request, content_type, accept);
        let request = RawRequest {
            body: Some(sent),
            ..request
        };

        let read = resolver.read_request(&request);
        let typed = PostItem::from_raw_request(read.serialization, request.clone()).unwrap();
        assert_eq!(typed.body, item());

        let write = resolver.write_response(&request);
        let response = post_item::Response200::new(typed.body).into();
        let raw = write.label(PostItem::to_raw_response(write.serialization, response));
        assert_eq!(raw.headers["Content-Type"], [accept]);
        assert_eq!(raw.body, Some(received));

        let read = resolver.read_response(&raw);
        let response = PostItem::from_raw_response(read.serialization, raw.clone());
        assert_eq!(response, Ok(post_item::Response200::new(item()).into()));
    }
}

#[test]
fn an_uploaded_file_is_a_base64_string_in_the_format_of_its_content_type() {
    let file = br#"{ "a": 1 }"#.to_vec();
    let base64 = br#""eyAiYSI6IDEgfQ==""#;
    for (content_type, format, body) in [
        (JSON, AppFormat::Json, base64.to_vec()),
        (REVERSED, AppFormat::Reversed, reversed(base64)),
    ] {
        let request = upload_file::Request::new("a.json".into(), file.clone());
        let raw = UploadFile::to_raw_request(&format, request);
        assert_eq!(raw.body, Some(body));

        let resolver = resolver();
        let raw = with_headers(raw, content_type, "*/*");
        let read = resolver.read_request(&raw);
        let typed = UploadFile::from_raw_request(read.serialization, raw.clone()).unwrap();
        assert_eq!(typed.body, file);
    }
}

#[test]
fn an_endpoint_answers_with_bytes_or_with_another_type() {
    let request = download_file::Request::new("cat.png".into());
    let request = DownloadFile::to_raw_request(&AppFormat::Json, request);
    let request = with_headers(request, JSON, JSON);
    let resolver = resolver();
    let write = resolver.write_response(&request);

    let found = download_file::Response200::new(b"\x89PNG".to_vec());
    let missing = download_file::Response404::new(Problem {
        message: "no cat".into(),
    });
    for (response, body) in [
        (
            download_file::Response::from(found),
            br#""iVBORw==""#.to_vec(),
        ),
        (missing.into(), br#"{"message":"no cat"}"#.to_vec()),
    ] {
        let raw: RawResponse = write.label(DownloadFile::to_raw_response(
            write.serialization,
            response.clone(),
        ));
        assert_eq!(raw.headers["Content-Type"], [JSON]);
        assert_eq!(raw.body, Some(body));

        let read = resolver.read_response(&raw);
        let received = DownloadFile::from_raw_response(read.serialization, raw.clone());
        assert_eq!(received, Ok(response));
    }
}

#[test]
fn a_type_with_bytes_is_sent_as_json_or_in_parts() {
    let attachment = Attachment {
        file: b"\x89PNG".to_vec(),
        preview: None,
        pages: vec![b"a".to_vec()],
        item: item(),
    };
    let resolver = ContentTypeSerializationResolver::default();
    for (accept, content_type) in [
        (JSON, JSON),
        ("multipart/form-data", "multipart/form-data; boundary="),
    ] {
        let request = post_attachment::Request::new(attachment.clone());
        let request = PostAttachment::to_raw_request(&StandardFormat::Json, request);
        let request = with_headers(request, JSON, accept);
        let write = resolver.write_response(&request);
        let response = post_attachment::Response200::new(attachment.clone()).into();
        let raw = write.label(PostAttachment::to_raw_response(
            write.serialization,
            response,
        ));
        assert!(raw.headers["Content-Type"][0].starts_with(content_type));

        let read = resolver.read_response(&raw);
        let response = PostAttachment::from_raw_response(read.serialization, raw.clone());
        assert_eq!(
            response,
            Ok(post_attachment::Response200::new(attachment.clone()).into())
        );
    }
}
