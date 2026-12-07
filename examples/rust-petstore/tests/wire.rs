//! What the generated code puts on the wire, for the contract in `wire.ws`: parameters of refined, enum and object
//! types, optional parameters, statuses the contract does not list, path segments and `Send` futures.

#[rustfmt::skip]
mod generated;

use std::any::{Any, TypeId};
use std::collections::HashMap;
use std::fmt::{Debug, Display};
use std::future::Future;
use std::pin::pin;
use std::str::FromStr;
use std::task::{Context, Poll, Waker};

use generated::client::Client;
use generated::endpoint::{get_calendar, get_note, post_note};
use generated::model::{message_id::MessageId, note::Note, role::Role, token::Token};
use generated::wirespec::*;
use wirespec_petstore::generated::endpoint::get_pet_by_id::GetPetById::Call as _;
use wirespec_petstore::serialization::Json;
use wirespec_petstore::transportation::Http;

use get_calendar::GetCalendar;
use get_note::GetNote;
use post_note::PostNote;

/// Writes a `Note` as `id:text` and a `Token` as its issuer, and every parameter with `Display` and `FromStr`.
struct Text;

impl Serialization for Text {}
impl Serializer for Text {}
impl Deserializer for Text {}

impl BodySerializer for Text {
    fn serialize_body<T: 'static>(&self, body: &T, _: TypeId) -> Vec<u8> {
        let body: &dyn Any = body;
        match (body.downcast_ref::<Note>(), body.downcast_ref::<Token>()) {
            (Some(note), _) => format!("{}:{}", note.id, note.text).into_bytes(),
            (_, Some(token)) => token.iss.clone().into_bytes(),
            _ => panic!("not a body of wire.ws"),
        }
    }
}

impl BodyDeserializer for Text {
    fn deserialize_body<T: 'static>(&self, raw: &[u8], r#type: TypeId) -> Result<T, WirespecError> {
        let text = String::from_utf8_lossy(raw).into_owned();
        let body: Box<dyn Any> = match text.split_once(':') {
            Some((id, text)) if r#type == TypeId::of::<Note>() => Box::new(Note {
                id: id.into(),
                text: text.into(),
            }),
            None if r#type == TypeId::of::<Token>() => Box::new(Token { iss: text }),
            _ => return Err(WirespecError::Deserialization(text)),
        };
        Ok(*body.downcast().unwrap())
    }
}

impl PathSerializer for Text {
    fn serialize_path<T: Display>(&self, value: &T, _: TypeId) -> String {
        value.to_string()
    }
}

impl PathDeserializer for Text {
    fn deserialize_path<T: FromStr>(&self, raw: &str, _: TypeId) -> Result<T, WirespecError>
    where
        T::Err: Debug,
    {
        raw.parse()
            .map_err(|error| WirespecError::Deserialization(format!("{error:?}")))
    }
}

impl ParamSerializer for Text {
    fn serialize_param<T: Display>(&self, value: &T, _: TypeId) -> String {
        value.to_string()
    }
}

impl ParamDeserializer for Text {
    fn deserialize_param<T: FromStr>(&self, value: &str, _: TypeId) -> Result<T, WirespecError>
    where
        T::Err: Debug,
    {
        value
            .parse()
            .map_err(|error| WirespecError::Deserialization(format!("{error:?}")))
    }
}

fn note(id: &str) -> Note {
    Note {
        id: id.into(),
        text: "hello".into(),
    }
}

fn message_id() -> MessageId {
    MessageId {
        value: "0123456789abcdef0123456789abcdef0123".into(),
    }
}

fn strings(values: &[&str]) -> Vec<String> {
    values.iter().map(|value| value.to_string()).collect()
}

fn raw_request(path: &[&str]) -> RawRequest {
    RawRequest {
        method: "GET".into(),
        path: strings(path),
        queries: HashMap::new(),
        headers: HashMap::new(),
        body: None,
    }
}

#[test]
fn a_status_the_contract_does_not_list_keeps_its_response() {
    let forbidden = RawResponse {
        status_code: 403,
        headers: HashMap::from([("Content-Type".into(), strings(&["application/json"]))]),
        body: Some(br#"{"code":"FORBIDDEN"}"#.to_vec()),
    };

    assert_eq!(
        GetNote::from_raw_response(&Text, forbidden.clone()),
        Err(WirespecError::UnexpectedStatus(forbidden))
    );
}

#[test]
fn refined_enum_list_and_object_parameters_are_written_and_read() {
    let request = post_note::Request::new(
        Role::ASSISTANT,
        vec![Role::USER, Role::ASSISTANT],
        Some(3),
        message_id(),
        Some(Token { iss: "me".into() }),
        note("n"),
    );

    let raw = PostNote::to_raw_request(&Text, request.clone());

    assert_eq!(raw.queries["role"], ["ASSISTANT"]);
    assert_eq!(raw.queries["roles"], ["USER", "ASSISTANT"]);
    assert_eq!(raw.queries["limit"], ["3"]);
    assert_eq!(raw.headers["Note-Id"], [message_id().value]);
    assert_eq!(raw.headers["token"], ["me"]);

    let lowercase_headers = RawRequest {
        headers: raw
            .headers
            .iter()
            .map(|(name, values)| (name.to_lowercase(), values.clone()))
            .collect(),
        ..raw
    };
    assert_eq!(
        PostNote::from_raw_request(&Text, lowercase_headers),
        Ok(request)
    );

    let response = post_note::Response::from(post_note::Response200::new(message_id(), note("n")));
    let raw = PostNote::to_raw_response(&Text, response.clone());
    assert_eq!(raw.headers["Note-Id"], [message_id().value]);
    assert_eq!(PostNote::from_raw_response(&Text, raw), Ok(response));
}

#[test]
fn a_parameter_that_cannot_be_read_is_named_in_the_error() {
    let mut raw = PostNote::to_raw_request(
        &Text,
        post_note::Request::new(Role::USER, vec![], None, message_id(), None, note("n")),
    );
    raw.queries.insert("role".into(), strings(&["NOPE"]));

    let Err(WirespecError::Deserialization(message)) = PostNote::from_raw_request(&Text, raw)
    else {
        panic!("expected a deserialization error")
    };
    assert!(message.starts_with("parameter role: "), "{message}");
}

#[test]
fn a_required_parameter_that_is_missing_or_has_no_value_is_missing() {
    let mut raw = PostNote::to_raw_request(
        &Text,
        post_note::Request::new(Role::USER, vec![], None, message_id(), None, note("n")),
    );

    raw.queries.insert("role".into(), vec![]);
    assert_eq!(
        PostNote::from_raw_request(&Text, raw.clone()),
        Err(WirespecError::MissingParameter("role".into()))
    );

    raw.queries.remove("role");
    assert_eq!(
        PostNote::from_raw_request(&Text, raw),
        Err(WirespecError::MissingParameter("role".into()))
    );
}

#[test]
fn an_empty_list_parameter_reads_back_as_an_empty_list() {
    let request = post_note::Request::new(Role::USER, vec![], None, message_id(), None, note("n"));

    let raw = PostNote::to_raw_request(&Text, request.clone());

    assert!(raw.queries["roles"].is_empty());
    assert_eq!(PostNote::from_raw_request(&Text, raw.clone()), Ok(request.clone()));

    let mut left_out = raw;
    left_out.queries.remove("roles");
    assert_eq!(PostNote::from_raw_request(&Text, left_out), Ok(request));
}

#[test]
fn an_absent_optional_parameter_is_left_out() {
    let raw = GetCalendar::to_raw_request(&Text, get_calendar::Request::new(None, None));
    assert!(raw.queries.is_empty());

    let request = get_calendar::Request::new(Some("2026".into()), None);
    let raw = GetCalendar::to_raw_request(&Text, request.clone());
    assert_eq!(
        raw.queries,
        HashMap::from([("from".into(), strings(&["2026"]))])
    );
    assert_eq!(GetCalendar::from_raw_request(&Text, raw), Ok(request));
}

#[test]
fn an_optional_parameter_without_a_value_is_absent() {
    let mut raw = raw_request(&["calendar"]);
    raw.queries.insert("from".into(), vec![]);
    raw.queries.insert("to".into(), strings(&["2027"]));

    assert_eq!(
        GetCalendar::from_raw_request(&Text, raw),
        Ok(get_calendar::Request::new(None, Some("2027".into())))
    );
}

#[test]
fn a_path_parameter_is_one_percent_encoded_segment() {
    let raw = GetNote::to_raw_request(&Text, get_note::Request::new("a/b c?d%é".into()));

    assert_eq!(raw.path, ["notes", "a%2Fb%20c%3Fd%25%C3%A9"]);
    assert_eq!(
        GetNote::from_raw_request(&Text, raw).map(|request| request.path.id),
        Ok("a/b c?d%é".into())
    );
    assert!(matches!(
        GetNote::from_raw_request(&Text, raw_request(&["notes", "%zz"])),
        Err(WirespecError::Deserialization(_))
    ));
}

struct Loopback;

impl Transportation for Loopback {
    async fn transport(&self, request: &RawRequest) -> Result<RawResponse, WirespecError> {
        Ok(RawResponse {
            status_code: 200,
            headers: HashMap::new(),
            body: Some(format!("{}:hello", request.path[1]).into_bytes()),
        })
    }
}

struct Notes;

impl get_note::GetNote::Handler for Notes {
    async fn get_note(&self, request: get_note::Request) -> get_note::Response {
        get_note::Response200::new(note(&request.path.id)).into()
    }
}

fn assert_send<T: Send>(_: &T) {}

/// Polls a future that does not wait, such as a call over [Loopback], to its end.
fn ready<F: Future>(future: F) -> F::Output {
    match pin!(future)
        .as_mut()
        .poll(&mut Context::from_waker(Waker::noop()))
    {
        Poll::Ready(output) => output,
        Poll::Pending => panic!("the future waits"),
    }
}

#[test]
fn calls_and_handlers_are_send() {
    use get_note::GetNote::{Call as _, Handler as _};

    let client = Client {
        serialization: Text,
        transportation: Loopback,
    };
    assert_send(&Notes.get_note(get_note::Request::new("n".into())));
    assert_send(&Loopback.transport(&raw_request(&[])));

    let called = std::thread::spawn(move || {
        let call = client.get_note("n".into());
        assert_send(&call);
        ready(call)
    })
    .join()
    .unwrap();
    assert_eq!(called, Ok(get_note::Response200::new(note("n")).into()));

    let petstore = wirespec_petstore::generated::client::Client {
        serialization: Json,
        transportation: Http::new("http://127.0.0.1:1"),
    };
    assert_send(&petstore.get_pet_by_id(1));
}
