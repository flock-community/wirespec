//! Serves the Petstore with actix-web.
//!
//! Every generated endpoint knows its path template and method (`Api`), and converts between the raw
//! and the typed request and response. `route!` hands those to actix-web, and `PetStore` implements
//! the typed `Handler` of each endpoint. `SERIALIZATION` chooses the serialization of each request
//! and response: add a content type to it to serve that type as well.

use std::sync::LazyLock;

use actix_web::http::{Method, StatusCode};
use actix_web::{HttpRequest, HttpResponse, web};

use crate::generated::endpoint::{find_pets_by_status, get_pet_by_id, place_order};
use crate::generated::model::{
    category::Category, order::Order, order_status::OrderStatus, pet::Pet, pet_status::PetStatus,
    tag::Tag,
};
use crate::generated::wirespec::{Enum, RawRequest, RawResponse, Server};
use crate::resolver::{ContentTypeSerializationResolver, SerializationResolver};
use crate::serialization::Json;
use crate::{group, ungroup};

macro_rules! route {
    ($config:ident, $endpoint:ident :: $api:ident) => {
        $config.route(
            $endpoint::$api::Api.path_template(),
            web::method(
                Method::from_bytes(format!("{:?}", $endpoint::$api::Api.method()).as_bytes())
                    .unwrap(),
            )
            .to(|http: HttpRequest, body: web::Bytes| async move {
                let raw_request = to_raw_request(&http, body);
                let read = SERIALIZATION.read_request(&raw_request);
                match $endpoint::$api::from_raw_request(read.serialization, raw_request.clone()) {
                    Ok(request) => {
                        let response =
                            <PetStore as $endpoint::$api::Handler>::$endpoint(&PetStore, request)
                                .await;
                        // The type the request accepts, or the first serialization.
                        let write = SERIALIZATION.write_response(&raw_request);
                        to_http_response(
                            $endpoint::$api::to_raw_response(write.serialization, response),
                            write.content_type,
                        )
                    }
                    // A request the contract does not allow: say what is wrong with it.
                    Err(error) => HttpResponse::BadRequest().body(error.to_string()),
                }
            }),
        )
    };
}

/// The Petstore serves JSON. To serve another content type too, make an enum over the formats that implements
/// `Serialization` and add a variant per format: see `tests/content_types.rs`.
static SERIALIZATION: LazyLock<ContentTypeSerializationResolver<Json>> =
    LazyLock::new(|| ContentTypeSerializationResolver::new(("application/json", Json)));

pub fn configure(config: &mut web::ServiceConfig) {
    route!(config, find_pets_by_status::FindPetsByStatus);
    route!(config, get_pet_by_id::GetPetById);
    route!(config, place_order::PlaceOrder);
}

fn to_raw_request(http: &HttpRequest, body: web::Bytes) -> RawRequest {
    let queries = web::Query::<Vec<(String, String)>>::from_query(http.query_string())
        .map(web::Query::into_inner)
        .unwrap_or_default();
    RawRequest {
        method: http.method().to_string(),
        path: http
            .match_info()
            .as_str()
            .split('/')
            .filter(|segment| !segment.is_empty())
            .map(String::from)
            .collect(),
        queries: group(queries),
        headers: group(http.headers().iter().map(|(name, value)| {
            (
                name.to_string(),
                value.to_str().unwrap_or_default().to_string(),
            )
        })),
        body: Some(body.to_vec()).filter(|body| !body.is_empty()),
    }
}

/// A body gets the content type of the serialization that wrote it, unless the contract declares one.
fn to_http_response(raw: RawResponse, content_type: &str) -> HttpResponse {
    let mut response = HttpResponse::build(
        StatusCode::from_u16(raw.status_code as u16).expect("invalid status code"),
    );
    ungroup(&raw.headers).for_each(|(name, value)| {
        response.append_header((name.as_str(), value.as_str()));
    });
    let declares_content_type = raw
        .headers
        .keys()
        .any(|name| name.eq_ignore_ascii_case("Content-Type"));
    match raw.body {
        Some(body) if declares_content_type => response.body(body),
        Some(body) => response.content_type(content_type).body(body),
        None => response.finish(),
    }
}

struct PetStore;

impl find_pets_by_status::FindPetsByStatus::Handler for PetStore {
    async fn find_pets_by_status(
        &self,
        request: find_pets_by_status::Request,
    ) -> find_pets_by_status::Response {
        let pets = pets()
            .into_iter()
            .filter(|pet| {
                pet.status.as_ref().is_some_and(|status| {
                    request.queries.status.iter().any(|it| it == status.label())
                })
            })
            .collect();
        find_pets_by_status::Response200::new(pets).into()
    }
}

impl get_pet_by_id::GetPetById::Handler for PetStore {
    async fn get_pet_by_id(&self, request: get_pet_by_id::Request) -> get_pet_by_id::Response {
        match pets()
            .into_iter()
            .find(|pet| pet.id == Some(request.path.pet_id))
        {
            Some(pet) => get_pet_by_id::Response200::new(pet).into(),
            None => get_pet_by_id::Response404::new().into(),
        }
    }
}

impl place_order::PlaceOrder::Handler for PetStore {
    async fn place_order(&self, request: place_order::Request) -> place_order::Response {
        let order = Order {
            id: Some(1),
            status: Some(OrderStatus::Placed),
            ..request.body
        };
        place_order::Response200::new(order).into()
    }
}

fn pets() -> Vec<Pet> {
    vec![
        Pet {
            id: Some(1),
            name: "Rex".into(),
            category: Some(Category {
                id: Some(1),
                name: Some("Dogs".into()),
            }),
            tags: Some(vec![Tag {
                id: Some(1),
                name: Some("good boy".into()),
            }]),
            status: Some(PetStatus::Available),
            ..Default::default()
        },
        Pet {
            id: Some(2),
            name: "Tom".into(),
            category: Some(Category {
                id: Some(2),
                name: Some("Cats".into()),
            }),
            status: Some(PetStatus::Sold),
            ..Default::default()
        },
    ]
}
