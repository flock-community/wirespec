mod generated;

use std::any::{Any, TypeId};
use std::collections::HashMap;
use std::fmt::{Debug, Display};
use std::str::FromStr;

use generated::endpoint::{get_archive, get_latest_note, get_note, get_picture, put_note};
use generated::mcp_handlers::McpHandlers;
use generated::mcp_tools::McpTools;
use generated::wirespec::*;
use rmcp::serde_json::{self, Value};

struct Notes;

impl get_note::GetNote::Handler for Notes {
    async fn get_note(&self, request: get_note::Request) -> get_note::Response {
        match request.path.id.as_str() {
            "none" => get_note::Response404::new("No such note".to_string()).into(),
            id => get_note::Response200::new(3, format!("Note {}, lines {}", id, request.queries.lines.map_or("null".to_string(), |lines| lines.to_string()))).into(),
        }
    }
}

impl get_latest_note::GetLatestNote::Handler for Notes {
    async fn get_latest_note(&self, _request: get_latest_note::Request) -> get_latest_note::Response {
        get_latest_note::Response200::new("The latest note".to_string()).into()
    }
}

impl put_note::PutNote::Handler for Notes {
    async fn put_note(&self, request: put_note::Request) -> put_note::Response {
        assert_eq!(request.body, "Milk & \"eggs\"");
        assert_eq!(request.headers.editor.as_deref(), Some("Ann"));
        put_note::Response204::new().into()
    }
}

impl get_picture::GetPicture::Handler for Notes {
    async fn get_picture(&self, _request: get_picture::Request) -> get_picture::Response {
        get_picture::Response200::new("image/png".to_string(), vec![255, 0, 1]).into()
    }
}

impl get_archive::GetArchive::Handler for Notes {
    async fn get_archive(&self, _request: get_archive::Request) -> get_archive::Response {
        get_archive::Response200::new(vec![255, 0, 1, 2]).into()
    }
}

struct TextSerialization;

fn cast<T: 'static>(value: impl Any) -> Option<T> {
    (Box::new(value) as Box<dyn Any>).downcast::<T>().ok().map(|value| *value)
}

impl BodySerializer for TextSerialization {
    fn serialize_body<T: 'static>(&self, t: &T, _type: TypeId) -> Vec<u8> {
        (t as &dyn Any).downcast_ref::<String>().map(|text| text.clone().into_bytes()).unwrap_or_default()
    }
}
impl BodyDeserializer for TextSerialization {
    fn deserialize_body<T: 'static>(&self, raw: &[u8], _type: TypeId) -> Result<T, WirespecError> {
        cast(String::from_utf8_lossy(raw).into_owned()).ok_or(WirespecError::MissingBody)
    }
}
impl PathSerializer for TextSerialization {
    fn serialize_path<T: Display>(&self, t: &T, _type: TypeId) -> String {
        t.to_string()
    }
}
impl PathDeserializer for TextSerialization {
    fn deserialize_path<T: FromStr>(&self, raw: &str, _type: TypeId) -> Result<T, WirespecError>
    where
        T::Err: Debug,
    {
        raw.parse().map_err(|error| WirespecError::Deserialization(format!("{:?}", error)))
    }
}
impl ParamSerializer for TextSerialization {
    fn serialize_param<T: Display>(&self, value: &T, _type: TypeId) -> String {
        value.to_string()
    }
}
impl ParamDeserializer for TextSerialization {
    fn deserialize_param<T: FromStr>(&self, value: &str, _type: TypeId) -> Result<T, WirespecError>
    where
        T::Err: Debug,
    {
        value.parse().map_err(|error| WirespecError::Deserialization(format!("{:?}", error)))
    }
}
impl Serializer for TextSerialization {}
impl Deserializer for TextSerialization {}

/// Calls the tool of every request of a file, which calls the handlers above.
#[tokio::main]
async fn main() {
    let tools = McpTools { transportation: McpHandlers { handlers: Notes, serialization: TextSerialization }, headers: |_| HashMap::new() };
    for line in std::fs::read_to_string(std::env::args().nth(1).unwrap()).unwrap().lines() {
        let request: Value = serde_json::from_str(line).unwrap();
        let arguments = request["params"]["arguments"].as_object().cloned().unwrap_or_default();
        let result = tools.call(request["params"]["name"].as_str().unwrap(), arguments, HashMap::new()).await.unwrap();
        println!("result: {}", serde_json::to_string(&result).unwrap());
    }
}
