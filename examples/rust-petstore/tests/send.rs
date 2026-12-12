//! The futures of the generated traits are `Send`, so a multi-threaded runtime can serve a handler and spawn a call.

use std::any::TypeId;
use std::collections::HashMap;
use std::future::Future;
use std::pin::pin;
use std::task::{Context, Poll, Waker};

use wirespec_petstore::generated::client::Client;
use wirespec_petstore::generated::endpoint::get_pet_by_id;
use wirespec_petstore::generated::model::pet::Pet;
use wirespec_petstore::generated::wirespec::{
    BodySerializer, RawRequest, RawResponse, Transportation, WirespecError,
};
use wirespec_petstore::serialization::Json;
use wirespec_petstore::transportation::Http;

use get_pet_by_id::GetPetById::{Call as _, Handler as _};

fn rex(id: i64) -> Pet {
    Pet {
        id: Some(id),
        name: "Rex".into(),
        ..Default::default()
    }
}

/// Answers every request with the pet whose id is the last segment of the path.
struct Loopback;

impl Transportation for Loopback {
    async fn transport(&self, request: &RawRequest) -> Result<RawResponse, WirespecError> {
        let id = request
            .path
            .last()
            .and_then(|id| id.parse().ok())
            .unwrap_or_default();
        Ok(RawResponse {
            status_code: 200,
            headers: HashMap::new(),
            body: Some(Json.serialize_body(&rex(id), TypeId::of::<Pet>())),
        })
    }
}

struct Pets;

impl get_pet_by_id::GetPetById::Handler for Pets {
    async fn get_pet_by_id(&self, request: get_pet_by_id::Request) -> get_pet_by_id::Response {
        get_pet_by_id::Response200::new(rex(request.path.pet_id)).into()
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
fn calls_handlers_and_transports_are_send() {
    let raw_request = RawRequest {
        method: "GET".into(),
        path: vec!["pet".into(), "1".into()],
        queries: HashMap::new(),
        headers: HashMap::new(),
        body: None,
    };
    assert_send(&Pets.get_pet_by_id(get_pet_by_id::Request::new(1)));
    assert_send(&Loopback.transport(&raw_request));
    assert_send(
        &Client {
            serialization: Json,
            transportation: Http::new("http://127.0.0.1:1"),
        }
        .get_pet_by_id(1),
    );

    let client = Client {
        serialization: Json,
        transportation: Loopback,
    };
    let called = std::thread::spawn(move || {
        let call = client.get_pet_by_id(7);
        assert_send(&call);
        ready(call)
    })
    .join()
    .unwrap();
    assert_eq!(called, Ok(get_pet_by_id::Response200::new(rex(7)).into()));
}
