mod generated;

use std::collections::HashMap;

use generated::mcp_tools::McpTools;
use generated::wirespec::{RawRequest, RawResponse, Transportation, WirespecError};
use http_body_util::{BodyExt, Full};
use rmcp::serde_json::Value;
use rmcp::transport::streamable_http_server::session::never::NeverSessionManager;
use rmcp::transport::{StreamableHttpServerConfig, StreamableHttpService};

#[derive(Clone)]
struct Petstore;

impl Transportation for Petstore {
    async fn transport(&self, request: &RawRequest) -> Result<RawResponse, WirespecError> {
        match request.path.last().map(String::as_str) {
            Some("broken") => Err(WirespecError::MissingBody),
            Some("forbidden") => response(403, "text/plain", b"No access".to_vec()),
            Some("empty") => Ok(RawResponse { status_code: 204, headers: HashMap::new(), body: None }),
            Some("photo.png") => response(200, "image/png", vec![255, 0, 1]),
            Some("photo.pdf") => response(200, "application/pdf", vec![255, 0, 1, 2]),
            _ => response(200, "text/plain;charset=UTF-8", echo(request).into_bytes()),
        }
    }
}

fn response(status_code: i32, content_type: &str, body: Vec<u8>) -> Result<RawResponse, WirespecError> {
    let headers = HashMap::from([("content-type".to_string(), vec![content_type.to_string()]), ("X-Total".to_string(), vec!["7".to_string()])]);
    Ok(RawResponse { status_code, headers, body: Some(body) })
}

fn echo(request: &RawRequest) -> String {
    let sorted = |values: &HashMap<String, Vec<String>>, prefix: &str, separator: &str| {
        let mut lines: Vec<String> = values.iter().map(|(name, values)| format!("{prefix}{name}{separator}{}", values.join("|"))).collect();
        lines.sort();
        lines
    };
    let mut lines = vec![format!("{} {}", request.method, request.path.join("|"))];
    lines.extend(sorted(&request.queries, "?", "="));
    lines.extend(sorted(&request.headers, "", ": "));
    lines.push(request.body.as_ref().map_or("no body".to_string(), |body| String::from_utf8_lossy(body).into_owned()));
    lines.join("\n")
}

/// Sends every request of a file to the generated server, and writes a line with the result of each.
#[tokio::main]
async fn main() {
    let tools = McpTools {
        transportation: Petstore,
        headers: |context| {
            let authorization = context.extensions.get::<http::request::Parts>().and_then(|parts| parts.headers.get("authorization")).and_then(|value| value.to_str().ok());
            HashMap::from([("Authorization".to_string(), authorization.into_iter().map(String::from).collect())])
        },
    };
    let config = StreamableHttpServerConfig::default().with_legacy_session_mode(false).with_json_response(true);
    let service = StreamableHttpService::new(move || Ok(tools.clone()), NeverSessionManager::default().into(), config);
    for line in std::fs::read_to_string(std::env::args().nth(1).unwrap()).unwrap().lines() {
        let request = http::Request::post("http://localhost/mcp")
            .header("Host", "localhost")
            .header("Authorization", "Bearer token")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .body(Full::<bytes::Bytes>::from(line.to_string()))
            .unwrap();
        let body = service.handle(request).await.into_body().collect().await.unwrap().to_bytes();
        let answer: Value = rmcp::serde_json::from_slice(&body).unwrap_or_else(|_| panic!("{}", String::from_utf8_lossy(&body)));
        println!("result: {}", answer.get("result").unwrap_or(&answer));
    }
}
