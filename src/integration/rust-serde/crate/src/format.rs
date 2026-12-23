use std::any::{Any, TypeId};
use std::fmt::{Debug, Display};
use std::str::FromStr;

use base64::Engine;
use base64::engine::general_purpose::STANDARD;
use serde::Serialize;
use serde::de::DeserializeOwned;

use crate::wirespec::*;

/// A data format for bodies, such as JSON. Every format is a [`Serialization`]: paths and parameters are text in all of
/// them. As in the Jackson integration, a body of the contract type `String` is sent and received as it is, and one of
/// type `Bytes` is a base64 string in the format. An absent `Bytes?` or `String?` is an empty body.
///
/// The functions are generic, so there is no `dyn Format`. To choose between formats at runtime, implement `Format` for
/// an enum with a variant per format.
pub trait Format {
    fn write<T: Serialize>(&self, body: &T) -> Vec<u8>;
    fn read<T: DeserializeOwned>(&self, raw: &[u8]) -> Result<T, WirespecError>;
}

pub struct Json;

impl Format for Json {
    fn write<T: Serialize>(&self, body: &T) -> Vec<u8> {
        serde_json::to_vec(body).expect("a generated type can be written as JSON")
    }

    fn read<T: DeserializeOwned>(&self, raw: &[u8]) -> Result<T, WirespecError> {
        let mut json = serde_json::Deserializer::from_slice(raw);
        let body = serde_path_to_error::deserialize(&mut json).map_err(invalid)?;
        json.end().map_err(invalid)?;
        Ok(body)
    }
}

impl<F: Format> BodySerializer for F {
    fn serialize_body<T: Serialize + 'static>(&self, body: &T, _: TypeId) -> Vec<u8> {
        let any: &dyn Any = body;
        if let Some(bytes) = any.downcast_ref::<Vec<u8>>() {
            self.write(&STANDARD.encode(bytes))
        } else if let Some(bytes) = any.downcast_ref::<Option<Vec<u8>>>() {
            bytes
                .as_ref()
                .map(|bytes| self.write(&STANDARD.encode(bytes)))
                .unwrap_or_default()
        } else if let Some(text) = any.downcast_ref::<String>() {
            text.as_bytes().to_vec()
        } else if let Some(text) = any.downcast_ref::<Option<String>>() {
            text.clone().unwrap_or_default().into_bytes()
        } else {
            self.write(body)
        }
    }
}

impl<F: Format> BodyDeserializer for F {
    fn deserialize_body<T: DeserializeOwned + 'static>(
        &self,
        raw: &[u8],
        _: TypeId,
    ) -> Result<T, WirespecError> {
        let mut body: Option<T> = None;
        let any: &mut dyn Any = &mut body;
        if let Some(bytes) = any.downcast_mut::<Option<Vec<u8>>>() {
            *bytes = Some(read_bytes(self, raw)?);
        } else if let Some(bytes) = any.downcast_mut::<Option<Option<Vec<u8>>>>() {
            *bytes = Some(if raw.is_empty() {
                None
            } else {
                Some(read_bytes(self, raw)?)
            });
        } else if let Some(text) = any.downcast_mut::<Option<String>>() {
            *text = Some(utf8(raw)?);
        } else if let Some(text) = any.downcast_mut::<Option<Option<String>>>() {
            *text = Some(Some(utf8(raw)?).filter(|text| !text.is_empty()));
        }
        body.map_or_else(|| self.read(raw), Ok)
    }
}

impl<F: Format> PathSerializer for F {
    fn serialize_path<T: Display>(&self, value: &T, _: TypeId) -> String {
        value.to_string()
    }
}

impl<F: Format> PathDeserializer for F {
    fn deserialize_path<T: FromStr>(&self, raw: &str, _: TypeId) -> Result<T, WirespecError>
    where
        T::Err: Debug,
    {
        parse(raw)
    }
}

impl<F: Format> ParamSerializer for F {
    fn serialize_param<T: Display>(&self, value: &T, _: TypeId) -> String {
        value.to_string()
    }
}

impl<F: Format> ParamDeserializer for F {
    fn deserialize_param<T: FromStr>(&self, value: &str, _: TypeId) -> Result<T, WirespecError>
    where
        T::Err: Debug,
    {
        parse(value)
    }
}

impl<F: Format> Serializer for F {}
impl<F: Format> Deserializer for F {}
impl<F: Format> Serialization for F {}

fn parse<T: FromStr>(text: &str) -> Result<T, WirespecError>
where
    T::Err: Debug,
{
    text.parse()
        .map_err(|error| WirespecError::Deserialization(format!("{text:?}: {error:?}")))
}

fn read_bytes(format: &impl Format, raw: &[u8]) -> Result<Vec<u8>, WirespecError> {
    STANDARD
        .decode(format.read::<String>(raw)?)
        .map_err(invalid)
}

fn utf8(raw: &[u8]) -> Result<String, WirespecError> {
    String::from_utf8(raw.to_vec()).map_err(invalid)
}

fn invalid(error: impl Display) -> WirespecError {
    WirespecError::Deserialization(error.to_string())
}
