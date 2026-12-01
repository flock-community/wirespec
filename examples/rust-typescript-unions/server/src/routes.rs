//! Serves the generated endpoints with actix-web.
//!
//! Every generated endpoint knows its path template and method (`Api`), and converts between the raw and the typed
//! request and response. `route!` hands those to actix-web, and `Payments` implements the typed `Handler` of each
//! endpoint.

use std::collections::HashMap;

use actix_web::http::{Method, StatusCode};
use actix_web::{HttpRequest, HttpResponse, web};

use crate::generated::endpoint::{get_payment_by_id, get_payments, pay};
use crate::generated::wirespec::{RawRequest, RawResponse, Server};
use crate::payments::Payments;
use crate::serialization::Json;

macro_rules! route {
    ($config:ident, $endpoint:ident :: $api:ident) => {
        $config.route(
            $endpoint::$api::Api.path_template(),
            web::method(
                Method::from_bytes(format!("{:?}", $endpoint::$api::Api.method()).as_bytes())
                    .unwrap(),
            )
            .to(
                |http: HttpRequest, body: web::Bytes, payments: web::Data<Payments>| async move {
                    match $endpoint::$api::from_raw_request(&Json, to_raw_request(&http, body)) {
                        Ok(request) => {
                            let response = <Payments as $endpoint::$api::Handler>::$endpoint(
                                &payments, request,
                            )
                            .await;
                            to_http_response($endpoint::$api::to_raw_response(&Json, response))
                        }
                        // A request the contract does not allow, such as a method that is no member of the
                        // union: say what is wrong with it.
                        Err(error) => HttpResponse::BadRequest().body(error.to_string()),
                    }
                },
            ),
        )
    };
}

pub fn configure(config: &mut web::ServiceConfig) {
    route!(config, pay::Pay);
    route!(config, get_payments::GetPayments);
    route!(config, get_payment_by_id::GetPaymentById);
}

/// The contract has no query parameters and reads no headers, so the raw request carries none.
fn to_raw_request(http: &HttpRequest, body: web::Bytes) -> RawRequest {
    RawRequest {
        method: http.method().to_string(),
        path: http
            .match_info()
            .as_str()
            .split('/')
            .filter(|segment| !segment.is_empty())
            .map(String::from)
            .collect(),
        queries: HashMap::new(),
        headers: HashMap::new(),
        body: Some(body.to_vec()).filter(|body| !body.is_empty()),
    }
}

fn to_http_response(raw: RawResponse) -> HttpResponse {
    let mut response = HttpResponse::build(
        StatusCode::from_u16(raw.status_code as u16).expect("invalid status code"),
    );
    match raw.body {
        Some(body) => response.content_type("application/json").body(body),
        None => response.finish(),
    }
}
