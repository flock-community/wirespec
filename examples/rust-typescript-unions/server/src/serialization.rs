//! JSON serialization for the generated code, built on `serde_json`.
//!
//! The RustSerde extension makes every generated model a serde type, so one implementation covers every body. A union
//! is `#[serde(untagged)]`: it is written as its member, and read as the first member the JSON fits.

use std::any::{TypeId, type_name};
use std::fmt::{Debug, Display};
use std::str::FromStr;

use serde::Serialize;
use serde::de::DeserializeOwned;

use crate::generated::wirespec::*;

pub struct Json;

impl Serialization for Json {}
impl Serializer for Json {}
impl Deserializer for Json {}

impl BodySerializer for Json {
    fn serialize_body<T: Serialize + 'static>(&self, body: &T, _: TypeId) -> Vec<u8> {
        serde_json::to_vec(body).expect("a generated model is serializable")
    }
}

impl BodyDeserializer for Json {
    fn deserialize_body<T: DeserializeOwned + 'static>(
        &self,
        raw: &[u8],
        _: TypeId,
    ) -> Result<T, WirespecError> {
        serde_json::from_slice(raw).map_err(|error| invalid::<T>(&error.to_string()))
    }
}

impl PathSerializer for Json {
    fn serialize_path<T: Display>(&self, value: &T, _: TypeId) -> String {
        value.to_string()
    }
}

impl PathDeserializer for Json {
    fn deserialize_path<T: FromStr>(&self, raw: &str, _: TypeId) -> Result<T, WirespecError>
    where
        T::Err: Debug,
    {
        raw.parse()
            .map_err(|error| invalid::<T>(&format!("{error:?}")))
    }
}

/// The contract has no query parameters and no headers, so the generated code never calls this.
impl ParamSerializer for Json {
    fn serialize_param<T: 'static>(&self, _: &T, _: TypeId) -> Vec<String> {
        unimplemented!("the contract has no {} parameter", type_name::<T>())
    }
}

/// The contract has no query parameters and no headers, so the generated code never calls this.
impl ParamDeserializer for Json {
    fn deserialize_param<T: 'static>(&self, _: &[String], _: TypeId) -> Result<T, WirespecError> {
        Err(invalid::<T>("the contract has no such parameter"))
    }
}

fn invalid<T>(reason: &str) -> WirespecError {
    WirespecError::Deserialization(format!("not a valid {}: {reason}", type_name::<T>()))
}
