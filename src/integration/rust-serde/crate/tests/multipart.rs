use std::any::TypeId;
use std::collections::HashMap;

use serde::{Deserialize, Serialize};
use wirespec_serde::wirespec::{
    BodyDeserializer, BodySerializer, RawRequest, RawResponse, WirespecError, bytes_as_base64,
};
use wirespec_serde::{ContentSerialization, Multipart};

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
struct Todo {
    name: String,
    #[serde(with = "bytes_as_base64")]
    icon: Vec<u8>,
}

/// Written the way the RustSerde extension generates it.
#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
struct Upload {
    #[serde(rename = "the \"file\"")]
    #[serde(with = "bytes_as_base64")]
    file: Vec<u8>,
    #[serde(with = "bytes_as_base64")]
    #[serde(default)]
    preview: Option<Vec<u8>>,
    #[serde(with = "bytes_as_base64")]
    pages: Vec<Vec<u8>>,
    description: String,
    size: Option<i32>,
    tags: Vec<String>,
    todo: Option<Todo>,
}

fn upload() -> Upload {
    Upload {
        // The bytes look like the end of a part.
        file: b"\x89PNG\r\n--wirespec--\r\n\r\n".to_vec(),
        preview: Some(vec![]),
        pages: vec![b"a".to_vec()],
        description: "a \"b\"".into(),
        size: Some(2),
        tags: vec![],
        todo: Some(Todo {
            name: "x".into(),
            icon: b"a".to_vec(),
        }),
    }
}

fn write<T: Serialize + 'static>(body: &T) -> Vec<u8> {
    Multipart.serialize_body(body, TypeId::of::<T>())
}

fn read<T: serde::de::DeserializeOwned + 'static>(raw: &[u8]) -> Result<T, WirespecError> {
    Multipart.deserialize_body(raw, TypeId::of::<T>())
}

fn response(body: Vec<u8>) -> RawResponse {
    RawResponse {
        status_code: 200,
        headers: HashMap::new(),
        body: Some(body),
    }
}

const MULTIPART: ContentSerialization<Multipart> = ContentSerialization {
    content_type: "multipart/form-data",
    serialization: &Multipart,
};

#[test]
fn a_type_is_written_and_read_in_parts() {
    for upload in [upload(), Upload::default()] {
        assert_eq!(read(&write(&upload)), Ok(upload));
    }
}

#[test]
fn a_file_has_its_bytes_and_another_field_is_json() {
    let raw = write(&Upload {
        file: b"hi".to_vec(),
        preview: None,
        size: None,
        ..upload()
    });
    let text = String::from_utf8(raw).unwrap();
    let boundary = text.lines().next().unwrap();
    let part = |name: &str, content_type: &str, content: &str| {
        format!(
            "{boundary}\r\nContent-Disposition: form-data; name=\"{name}\"; filename=\"{name}\"\r\nContent-Type: {content_type}\r\n\r\n{content}\r\n"
        )
    };
    let json = "application/json";
    let expected = [
        part("the %22file%22", "application/octet-stream", "hi"),
        part("pages", json, r#"["YQ=="]"#),
        part("description", json, r#""a \"b\"""#),
        part("tags", json, "[]"),
        part("todo", json, r#"{"icon":"YQ==","name":"x"}"#),
        format!("{boundary}--\r\n"),
    ];
    assert_eq!(text, expected.concat());
}

#[test]
fn a_label_has_the_boundary_of_the_body() {
    let body = write(&upload());
    let line = body.split(|byte| *byte == b'\r').next().unwrap();
    let boundary = std::str::from_utf8(&line[2..]).unwrap();
    let expected = [format!("multipart/form-data; boundary={boundary}")];

    let labelled = MULTIPART.label(response(body.clone()));
    assert_eq!(labelled.headers["Content-Type"], expected);

    let labelled = MULTIPART.label_request(RawRequest {
        method: "POST".into(),
        path: vec![],
        queries: HashMap::new(),
        headers: HashMap::new(),
        body: Some(body),
    });
    assert_eq!(labelled.headers["Content-Type"], expected);
}

#[test]
fn a_body_that_is_not_a_type_is_json() {
    let body = write(&vec![1, 2]);
    assert_eq!(body, b"[1,2]");
    let labelled = MULTIPART.label(response(body));
    assert_eq!(labelled.headers["Content-Type"], ["application/json"]);
}

#[test]
fn a_type_without_parts_is_read_back() {
    #[derive(Debug, PartialEq, Serialize, Deserialize)]
    struct Empty {
        size: Option<i32>,
    }
    let empty = Empty { size: None };
    let raw = write(&empty);
    let labelled = MULTIPART.label(response(raw.clone()));
    let text = String::from_utf8(raw.clone()).unwrap();
    let content_type = &labelled.headers["Content-Type"][0];
    let boundary = content_type.split_once("boundary=").unwrap().1;
    assert_eq!(text, format!("--{boundary}--\r\n"));
    assert_eq!(read(&raw), Ok(empty));
}

#[test]
fn the_form_of_a_browser_is_read() {
    #[derive(Debug, PartialEq, Deserialize, Serialize)]
    struct Browser {
        name: String,
        size: i32,
        checked: bool,
        #[serde(with = "bytes_as_base64")]
        files: Vec<Vec<u8>>,
        tags: Vec<String>,
        note: Option<String>,
    }
    let raw = [
        "------X\r\ncontent-disposition: form-data; name=\"name\"\r\n\r\nBob; \"B\"\r\n",
        "------X  \r\nContent-Disposition: form-data; name=size\r\n\r\n2\r\n",
        "------X\r\nContent-Disposition: form-data; name=\"checked\"\r\n\r\ntrue\r\n",
        "------X\r\nContent-Disposition: form-data; filename=\"name=a;b.json\"; name=\"files\"\r\nContent-Type: application/json\r\n\r\n{ \"a\": 1 }\r\n",
        "------X\r\nContent-Disposition: form-data; name=\"files\"; filename=\"\"\r\nContent-Type: text/plain\r\n\r\n\r\n",
        "------X\r\nContent-Disposition: form-data; name=\"tags\"\r\n\r\n1\r\n",
        "------X\r\nContent-Disposition: form-data; name=\"unknown\"\r\n\r\n1\r\n",
        "------X--\r\n",
    ]
    .concat();
    assert_eq!(
        read(raw.as_bytes()),
        Ok(Browser {
            name: "Bob; \"B\"".into(),
            size: 2,
            checked: true,
            files: vec![br#"{ "a": 1 }"#.to_vec(), vec![]],
            tags: vec!["1".into()],
            note: None,
        })
    );
}

#[test]
fn a_broken_body_is_an_error() {
    let raw = write(&upload());
    for broken in [
        &b""[..],
        b"--",
        b"hi",
        b"{}",
        b"--a\r\n",
        b"--a\r\n\r\nx\r\n--a--",
    ] {
        assert!(read::<Upload>(broken).is_err());
    }
    for end in 0..raw.len() - 4 {
        assert!(read::<Upload>(&raw[..end]).is_err(), "{end}");
    }
}

#[test]
fn an_error_names_the_field() {
    let raw = b"--a\r\nContent-Disposition: form-data; name=\"name\"\r\n\r\n\xff\r\n--a--\r\n";
    let error = read::<Todo>(raw).unwrap_err().to_string();
    assert!(
        error.starts_with("Cannot deserialize: name: invalid utf-8"),
        "{error}"
    );
}
