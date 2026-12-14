//! Serves one API in several content types. The serialization traits have generic methods, so a resolver cannot hand
//! out a `&dyn Serialization`: it hands out one type. `Format` is that type, an enum with a variant per content type,
//! and every method matches on the variant. Here the second format is JSON written backwards, a stand-in for XML or
//! another format a crate provides.

use std::any::TypeId;
use std::collections::HashMap;
use std::fmt::{Debug, Display};
use std::str::FromStr;

use wirespec_petstore::generated::endpoint::place_order;
use wirespec_petstore::generated::model::order::Order;
use wirespec_petstore::generated::wirespec::{
    BodyDeserializer, BodySerializer, Deserializer, ParamDeserializer, ParamSerializer,
    PathDeserializer, PathSerializer, RawRequest, RawResponse, Serialization, Serializer,
    WirespecError,
};
use wirespec_petstore::resolver::{ContentTypeSerializationResolver, SerializationResolver};
use wirespec_petstore::serialization::Json;

use place_order::PlaceOrder;

enum Format {
    Json,
    Reversed,
}

impl BodySerializer for Format {
    fn serialize_body<T: 'static>(&self, body: &T, r#type: TypeId) -> Vec<u8> {
        let json = Json.serialize_body(body, r#type);
        match self {
            Format::Json => json,
            Format::Reversed => json.into_iter().rev().collect(),
        }
    }
}

impl BodyDeserializer for Format {
    fn deserialize_body<T: 'static>(&self, raw: &[u8], r#type: TypeId) -> Result<T, WirespecError> {
        match self {
            Format::Json => Json.deserialize_body(raw, r#type),
            Format::Reversed => {
                Json.deserialize_body(&raw.iter().rev().copied().collect::<Vec<u8>>(), r#type)
            }
        }
    }
}

// Paths and parameters are text in every content type: only the body differs.
impl PathSerializer for Format {
    fn serialize_path<T: Display>(&self, value: &T, r#type: TypeId) -> String {
        Json.serialize_path(value, r#type)
    }
}

impl PathDeserializer for Format {
    fn deserialize_path<T: FromStr>(&self, raw: &str, r#type: TypeId) -> Result<T, WirespecError>
    where
        T::Err: Debug,
    {
        Json.deserialize_path(raw, r#type)
    }
}

impl ParamSerializer for Format {
    fn serialize_param<T: Display>(&self, value: &T, r#type: TypeId) -> String {
        Json.serialize_param(value, r#type)
    }
}

impl ParamDeserializer for Format {
    fn deserialize_param<T: FromStr>(&self, value: &str, r#type: TypeId) -> Result<T, WirespecError>
    where
        T::Err: Debug,
    {
        Json.deserialize_param(value, r#type)
    }
}

impl Serializer for Format {}
impl Deserializer for Format {}
impl Serialization for Format {}

fn resolver() -> ContentTypeSerializationResolver<Format> {
    ContentTypeSerializationResolver::new(("application/json", Format::Json))
        .with("application/vnd.reversed", Format::Reversed)
}

fn headers(headers: &[(&str, &str)]) -> HashMap<String, Vec<String>> {
    headers
        .iter()
        .map(|(name, value)| (name.to_string(), vec![value.to_string()]))
        .collect()
}

fn order() -> Order {
    Order {
        pet_id: Some(1),
        quantity: Some(2),
        ..Default::default()
    }
}

/// What a client does: write the request in a content type, and say which one it sends and which one it accepts.
fn placed_order(format: Format, content_type: &str, accept: &str) -> RawRequest {
    RawRequest {
        headers: headers(&[("content-type", content_type), ("Accept", accept)]),
        ..PlaceOrder::to_raw_request(&format, place_order::Request::new(order()))
    }
}

/// What a server does: read the request by its `Content-Type`, and write the response in the type it accepts.
fn serve(request: RawRequest) -> RawResponse {
    let resolver = resolver();
    let read = resolver.read_request(&request);
    let order = PlaceOrder::from_raw_request(read.serialization, request.clone())
        .expect("a valid order")
        .body;
    let write = resolver.write_response(&request);
    let response = PlaceOrder::to_raw_response(
        write.serialization,
        place_order::Response200::new(order).into(),
    );
    RawResponse {
        headers: headers(&[("Content-Type", write.content_type)]),
        ..response
    }
}

/// What a client does with the response: read it by its `Content-Type`.
fn read(response: RawResponse) -> place_order::Response {
    let resolver = resolver();
    let read = resolver.read_response(&response);
    PlaceOrder::from_raw_response(read.serialization, response.clone()).expect("a valid response")
}

#[test]
fn reads_and_writes_each_message_in_its_content_type() {
    let request = placed_order(
        Format::Reversed,
        "application/vnd.reversed",
        "application/json",
    );
    assert!(
        request
            .body
            .as_ref()
            .is_some_and(|body| body.ends_with(b"{"))
    );

    let response = serve(request);
    assert_eq!(response.headers["Content-Type"], vec!["application/json"]);
    assert!(
        response
            .body
            .as_ref()
            .is_some_and(|body| body.starts_with(b"{"))
    );
    assert_eq!(
        read(response),
        place_order::Response200::new(order()).into()
    );

    let response = serve(placed_order(
        Format::Json,
        "application/json",
        "application/vnd.reversed",
    ));
    assert_eq!(
        response.headers["Content-Type"],
        vec!["application/vnd.reversed"]
    );
    assert!(
        response
            .body
            .as_ref()
            .is_some_and(|body| body.ends_with(b"{"))
    );
    assert_eq!(
        read(response),
        place_order::Response200::new(order()).into()
    );
}

#[test]
fn falls_back_to_the_first_serialization() {
    let response = serve(placed_order(Format::Json, "application/json", "image/png"));
    assert_eq!(response.headers["Content-Type"], vec!["application/json"]);
    assert_eq!(resolver().write_request().content_type, "application/json");
}

#[test]
fn accept_follows_quality_then_order_and_the_most_specific_range() {
    let resolver = resolver();
    let accepted = |accept: &str| {
        resolver
            .write_response(&RawRequest {
                method: String::from("GET"),
                path: vec![],
                queries: HashMap::new(),
                headers: headers(&[("accept", accept)]),
                body: None,
            })
            .content_type
            .to_string()
    };
    assert_eq!(
        accepted("application/json;q=0.5, application/vnd.reversed"),
        "application/vnd.reversed"
    );
    assert_eq!(
        accepted("application/vnd.reversed, application/json"),
        "application/vnd.reversed"
    );
    assert_eq!(
        accepted("application/json;q=0, */*"),
        "application/vnd.reversed"
    );
    assert_eq!(
        accepted("application/*;q=0.1, application/json;q=0.2"),
        "application/json"
    );
    assert_eq!(accepted("*/*"), "application/json");
}

#[test]
fn ignores_the_parameters_of_a_content_type() {
    let response = RawResponse {
        status_code: 200,
        headers: headers(&[("Content-Type", "application/vnd.reversed; charset=utf-8")]),
        body: None,
    };
    assert_eq!(
        resolver().read_response(&response).content_type,
        "application/vnd.reversed"
    );
}
