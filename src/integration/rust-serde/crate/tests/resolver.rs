//! The same cases as `ContentTypeSerializationResolverTest` of the JVM integration.

use std::collections::HashMap;

use serde::Serialize;
use serde::de::DeserializeOwned;
use wirespec_serde::wirespec::{RawRequest, RawResponse, WirespecError};
use wirespec_serde::{ContentTypeSerializationResolver, Format, SerializationResolver};

struct Unused;

impl Format for Unused {
    fn write<T: Serialize>(&self, _: &T) -> Vec<u8> {
        unreachable!()
    }
    fn read<T: DeserializeOwned>(&self, _: &[u8]) -> Result<T, WirespecError> {
        unreachable!()
    }
}

fn resolver() -> ContentTypeSerializationResolver<Unused> {
    ContentTypeSerializationResolver::new(("application/json", Unused))
        .with("application/xml", Unused)
        .with("text/plain", Unused)
}

fn headers(name: &str, values: &[&str]) -> HashMap<String, Vec<String>> {
    HashMap::from([(
        name.into(),
        values.iter().map(|it| it.to_string()).collect(),
    )])
}

fn request(name: &str, values: &[&str]) -> RawRequest {
    RawRequest {
        method: "GET".into(),
        path: vec![],
        queries: HashMap::new(),
        headers: headers(name, values),
        body: None,
    }
}

fn response(name: &str, value: &str, body: Option<Vec<u8>>) -> RawResponse {
    RawResponse {
        status_code: 200,
        headers: headers(name, &[value]),
        body,
    }
}

#[test]
fn a_client_writes_its_requests_with_the_first_serialization() {
    assert_eq!(resolver().write_request().content_type, "application/json");
}

#[test]
fn a_message_is_read_by_its_content_type_or_with_the_first_serialization() {
    for (name, value, expected) in [
        ("Content-Type", "application/xml", "application/xml"),
        ("content-type", "Text/Plain; charset=utf-8", "text/plain"),
        (
            "Content-Type",
            "application/octet-stream",
            "application/json",
        ),
        ("Other", "application/xml", "application/json"),
    ] {
        let resolver = resolver();
        let read_request = resolver.read_request(&request(name, &[value])).content_type;
        let read_response = resolver
            .read_response(&response(name, value, None))
            .content_type;
        assert_eq!(
            (read_request, read_response),
            (expected, expected),
            "{value}"
        );
    }
}

#[test]
fn a_response_is_written_in_the_type_the_request_accepts() {
    for (accept, expected) in [
        (&[][..], "application/json"),
        (&["*/*"], "application/json"),
        (&["image/png"], "application/json"),
        (&["application/xml"], "application/xml"),
        (&["text/*"], "text/plain"),
        (&["application/xml;q=0.5, text/plain"], "text/plain"),
        (&["application/xml, text/plain"], "application/xml"),
        (&["application/xml;q=0.5", "text/plain;q=0.9"], "text/plain"),
        (&["application/json;q=0, */*"], "application/xml"),
        (
            &["application/*;q=0.1, application/json;q=0.2"],
            "application/json",
        ),
        (
            &["application/json;q=0, application/json, text/plain;q=0.1"],
            "text/plain",
        ),
    ] {
        assert_eq!(
            resolver()
                .write_response(&request("accept", accept))
                .content_type,
            expected,
            "{accept:?}"
        );
    }
}

#[test]
fn a_response_is_labelled_unless_it_has_a_content_type_or_no_body() {
    let resolver = resolver();
    let json = resolver.write_request();
    let label = |name, body| json.label(response(name, "image/png", body)).headers;
    assert_eq!(
        label("Other", Some(vec![]))["Content-Type"],
        ["application/json"]
    );
    assert_eq!(
        label("content-type", Some(vec![])),
        headers("content-type", &["image/png"])
    );
    assert_eq!(label("Other", None), headers("Other", &["image/png"]));
}
