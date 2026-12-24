use std::any::TypeId;

use serde::{Deserialize, Serialize};
use wirespec_serde::Json;
use wirespec_serde::wirespec::{BodyDeserializer, BodySerializer, WirespecError};

#[derive(Debug, PartialEq, Serialize, Deserialize)]
struct Item {
    tags: Vec<String>,
}

fn read<T: serde::de::DeserializeOwned + 'static>(raw: &[u8]) -> Result<T, WirespecError> {
    Json.deserialize_body(raw, TypeId::of::<T>())
}

#[test]
fn a_body_is_json() {
    let item = Item {
        tags: vec!["a".into()],
    };
    let raw = Json.serialize_body(&item, TypeId::of::<Item>());
    assert_eq!(raw, br#"{"tags":["a"]}"#);
    assert_eq!(read(&raw), Ok(item));
}

#[test]
fn an_error_names_the_field() {
    let error = read::<Item>(br#"{"tags":["a",1]}"#)
        .unwrap_err()
        .to_string();
    assert!(
        error.starts_with("Cannot deserialize: tags[1]: invalid type"),
        "{error}"
    );
}

#[test]
fn text_after_the_json_is_an_error() {
    assert!(read::<Item>(br#"{"tags":[]} x"#).is_err());
}

#[test]
fn bytes_are_a_base64_string() {
    let bytes = b"\x89PNG".to_vec();
    let raw = Json.serialize_body(&bytes, TypeId::of::<Vec<u8>>());
    assert_eq!(raw, br#""iVBORw==""#);
    assert_eq!(read(&raw), Ok(bytes));
    assert!(read::<Vec<u8>>(b"\x89PNG").is_err());
    assert!(read::<Vec<u8>>(br#""not base64""#).is_err());
}

#[test]
fn nullable_bytes_are_a_base64_string_or_an_empty_body() {
    for (bytes, expected) in [
        (Some(b"\x89PNG".to_vec()), &br#""iVBORw==""#[..]),
        (Some(vec![]), br#""""#),
        (None, b""),
    ] {
        let raw = Json.serialize_body(&bytes, TypeId::of::<Option<Vec<u8>>>());
        assert_eq!(raw, expected);
        assert_eq!(read(&raw), Ok(bytes));
    }
}

#[test]
fn a_string_is_not_json() {
    let text = "hi \"there\"".to_string();
    let raw = Json.serialize_body(&text, TypeId::of::<String>());
    assert_eq!(raw, text.as_bytes());
    assert_eq!(read(&raw), Ok(text));
    assert!(read::<String>(&[0xff]).is_err());
}

#[test]
fn a_nullable_string_is_not_json_either() {
    for (text, expected) in [(Some("hi".to_string()), &b"hi"[..]), (None, b"")] {
        let raw = Json.serialize_body(&text, TypeId::of::<Option<String>>());
        assert_eq!(raw, expected);
        assert_eq!(read(&raw), Ok(text));
    }
}

#[test]
fn a_string_inside_a_body_is_json() {
    let texts = vec!["hi".to_string()];
    let raw = Json.serialize_body(&texts, TypeId::of::<Vec<String>>());
    assert_eq!(raw, br#"["hi"]"#);
    assert_eq!(read(&raw), Ok(texts));
}
