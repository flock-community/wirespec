use std::any::TypeId;
use std::collections::HashMap;

use serde::{Deserialize, Serialize};
use wirespec_serde::wirespec::{
    BodyDeserializer, BodySerializer, RawRequest, RawResponse, WirespecError, bytes_as_base64,
};
use wirespec_serde::{
    ContentTypeSerializationResolver, Form, Json, OctetStream, SerializationResolver,
};

/// Written the way the RustSerde extension generates it.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
struct Attachment {
    #[serde(with = "bytes_as_base64")]
    file: Vec<u8>,
    #[serde(with = "bytes_as_base64")]
    #[serde(default)]
    preview: Option<Vec<u8>>,
    #[serde(with = "bytes_as_base64")]
    pages: Vec<Vec<u8>>,
    #[serde(with = "bytes_as_base64")]
    parts: HashMap<String, Option<Vec<u8>>>,
}

#[derive(Debug, PartialEq, Serialize, Deserialize)]
struct Search {
    text: String,
    size: i32,
    exact: bool,
    tags: Vec<String>,
    ids: Option<Vec<i64>>,
    page: Option<i32>,
}

#[derive(Debug, PartialEq, Serialize, Deserialize)]
struct Nested {
    search: Vec<Search>,
}

fn search(text: &str) -> Search {
    Search {
        text: text.into(),
        size: 2,
        exact: true,
        tags: vec!["a".into(), "b".into()],
        ids: Some(vec![1]),
        page: None,
    }
}

fn write<T: Serialize + 'static>(format: &impl BodySerializer, body: &T) -> String {
    String::from_utf8(format.serialize_body(body, TypeId::of::<T>())).unwrap()
}

fn read<T: serde::de::DeserializeOwned + 'static>(
    format: &impl BodyDeserializer,
    raw: &str,
) -> Result<T, WirespecError> {
    format.deserialize_body(raw.as_bytes(), TypeId::of::<T>())
}

#[test]
fn bytes_in_a_type_are_base64() {
    let attachment = Attachment {
        file: b"\x89PNG".to_vec(),
        preview: None,
        pages: vec![b"a".to_vec(), b"ab".to_vec(), b"abc".to_vec(), vec![]],
        parts: HashMap::from([("x".into(), Some(vec![0xfb, 0xff])), ("y".into(), None)]),
    };
    let raw = write(&Json, &attachment);
    let json: serde_json::Value = serde_json::from_str(&raw).unwrap();
    assert_eq!(
        json,
        serde_json::json!({
            "file": "iVBORw==",
            "preview": null,
            "pages": ["YQ==", "YWI=", "YWJj", ""],
            "parts": {"x": "+/8=", "y": null},
        })
    );
    assert_eq!(read(&Json, &raw), Ok(attachment));
}

#[test]
fn absent_bytes_are_none_and_other_text_is_an_error() {
    let read = |file: &str| {
        read::<Attachment>(
            &Json,
            &format!(r#"{{"file":"{file}","pages":[],"parts":{{}}}}"#),
        )
    };
    assert_eq!(read("YQ==").unwrap().preview, None);
    for file in ["YQ", "YQ=", "Y===", "====", "Y*==", "YQ==YQ=="] {
        let error = read(file).unwrap_err().to_string();
        assert!(
            error.starts_with("Cannot deserialize: file: not a base64 string"),
            "{error}"
        );
    }
}

#[test]
fn an_octet_stream_has_the_bytes_as_they_are() {
    let bytes = b"\x89PNG".to_vec();
    let raw = OctetStream.serialize_body(&bytes, TypeId::of::<Vec<u8>>());
    assert_eq!(raw, bytes);
    assert_eq!(
        OctetStream.deserialize_body(&raw, TypeId::of::<Vec<u8>>()),
        Ok(bytes)
    );
}

#[test]
fn an_octet_stream_has_any_other_type_as_json() {
    let raw = write(&OctetStream, &search("x"));
    assert_eq!(raw, write(&Json, &search("x")));
    assert_eq!(read(&OctetStream, &raw), Ok(search("x")));
}

#[test]
fn a_form_has_text_numbers_and_lists() {
    let search = search("a b&c=\u{e9}");
    let raw = write(&Form, &search);
    assert_eq!(
        raw,
        "text=a+b%26c%3D%C3%A9&size=2&exact=true&tags=a&tags=b&ids=1"
    );
    assert_eq!(read(&Form, &raw), Ok(search));
    assert!(read::<Search>(&Form, "text=a&size=many&exact=true&tags=a").is_err());
}

#[test]
fn a_nested_type_is_not_a_form() {
    let nested = Nested {
        search: vec![search("x")],
    };
    assert_eq!(write(&Form, &nested), write(&Json, &nested));
    assert!(read::<Nested>(&Form, "search=x").is_err());
}

#[test]
fn the_default_resolver_has_every_format() {
    let resolver = ContentTypeSerializationResolver::default();
    let bytes = b"\x89PNG".to_vec();
    for (content_type, expected) in [
        ("application/json", &br#""iVBORw==""#[..]),
        ("application/octet-stream", b"\x89PNG"),
    ] {
        let request = RawRequest {
            method: "POST".into(),
            path: vec![],
            queries: HashMap::new(),
            headers: HashMap::from([
                ("content-type".into(), vec![content_type.into()]),
                ("accept".into(), vec![content_type.into()]),
            ]),
            body: None,
        };
        let write = resolver.write_response(&request);
        let raw = write
            .serialization
            .serialize_body(&bytes, TypeId::of::<Vec<u8>>());
        assert_eq!(raw, expected);

        let response = write.label(RawResponse {
            status_code: 200,
            headers: HashMap::new(),
            body: Some(raw.clone()),
        });
        assert_eq!(response.headers["Content-Type"], [content_type]);

        let read = resolver.read_request(&request).serialization;
        assert_eq!(
            read.deserialize_body(&raw, TypeId::of::<Vec<u8>>()),
            Ok(bytes.clone())
        );
    }

    let form = "application/x-www-form-urlencoded; charset=utf-8";
    let response = RawResponse {
        status_code: 200,
        headers: HashMap::from([("content-type".into(), vec![form.into()])]),
        body: None,
    };
    let raw = write(&Form, &search("x"));
    assert_eq!(
        read(resolver.read_response(&response).serialization, &raw),
        Ok(search("x"))
    );
    assert_eq!(resolver.write_request().content_type, "application/json");
}
