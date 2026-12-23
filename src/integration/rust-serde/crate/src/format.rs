use std::any::{Any, TypeId};
use std::fmt::{Debug, Display};
use std::str::FromStr;

use serde::Serialize;
use serde::de::DeserializeOwned;

use crate::Multipart;
use crate::wirespec::bytes_as_base64::{decode, encode};
use crate::wirespec::*;

/// A data format for bodies, such as JSON. Every format is a [`Serialization`]: paths and parameters are text in all of
/// them. As in the Jackson integration, a body of the contract type `String` is sent and received as it is, and one of
/// type `Bytes` is a base64 string, unless the format writes it otherwise. An absent `Bytes?` or `String?` is an empty
/// body.
///
/// The functions are generic, so there is no `dyn Format`. To choose between formats at runtime, implement `Format` for
/// an enum with a variant per format.
pub trait Format {
    fn write<T: Serialize>(&self, body: &T) -> Vec<u8>;
    fn read<T: DeserializeOwned>(&self, raw: &[u8]) -> Result<T, WirespecError>;

    /// Writes a body of the contract type `Bytes`.
    fn write_bytes(&self, bytes: &[u8]) -> Vec<u8> {
        self.write(&encode(bytes))
    }

    /// Reads a body of the contract type `Bytes`.
    fn read_bytes(&self, raw: &[u8]) -> Result<Vec<u8>, WirespecError> {
        decode(&self.read::<String>(raw)?).ok_or_else(|| invalid("not a base64 string"))
    }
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

/// `application/octet-stream`: a body of type `Bytes` is sent and received as it is. The format has no form for any other
/// type, such as the error an endpoint answers with instead of a file, so that is JSON.
pub struct OctetStream;

impl Format for OctetStream {
    fn write<T: Serialize>(&self, body: &T) -> Vec<u8> {
        Json.write(body)
    }

    fn read<T: DeserializeOwned>(&self, raw: &[u8]) -> Result<T, WirespecError> {
        Json.read(raw)
    }

    fn write_bytes(&self, bytes: &[u8]) -> Vec<u8> {
        bytes.to_vec()
    }

    fn read_bytes(&self, raw: &[u8]) -> Result<Vec<u8>, WirespecError> {
        Ok(raw.to_vec())
    }
}

/// `application/x-www-form-urlencoded`: a type with fields of text, numbers, booleans and enums, and lists of them. A
/// list is a repeated field. A form has no nested types: a body with one is written as JSON, because writing cannot fail,
/// and reading one is an error.
pub struct Form;

impl Format for Form {
    fn write<T: Serialize>(&self, body: &T) -> Vec<u8> {
        serde_html_form::to_string(body).map_or_else(|_| Json.write(body), String::into_bytes)
    }

    fn read<T: DeserializeOwned>(&self, raw: &[u8]) -> Result<T, WirespecError> {
        serde_html_form::from_bytes(raw).map_err(invalid)
    }

    fn write_bytes(&self, bytes: &[u8]) -> Vec<u8> {
        Json.write_bytes(bytes)
    }

    fn read_bytes(&self, raw: &[u8]) -> Result<Vec<u8>, WirespecError> {
        Json.read_bytes(raw)
    }
}

/// The formats of this library as one type, for a resolver that chooses between them.
pub enum StandardFormat {
    Json,
    Form,
    Multipart,
    OctetStream,
}

impl Format for StandardFormat {
    fn write<T: Serialize>(&self, body: &T) -> Vec<u8> {
        match self {
            StandardFormat::Json => Json.write(body),
            StandardFormat::Form => Form.write(body),
            StandardFormat::Multipart => Multipart.write(body),
            StandardFormat::OctetStream => OctetStream.write(body),
        }
    }

    fn read<T: DeserializeOwned>(&self, raw: &[u8]) -> Result<T, WirespecError> {
        match self {
            StandardFormat::Json => Json.read(raw),
            StandardFormat::Form => Form.read(raw),
            StandardFormat::Multipart => Multipart.read(raw),
            StandardFormat::OctetStream => OctetStream.read(raw),
        }
    }

    fn write_bytes(&self, bytes: &[u8]) -> Vec<u8> {
        match self {
            StandardFormat::Json => Json.write_bytes(bytes),
            StandardFormat::Form => Form.write_bytes(bytes),
            StandardFormat::Multipart => Multipart.write_bytes(bytes),
            StandardFormat::OctetStream => OctetStream.write_bytes(bytes),
        }
    }

    fn read_bytes(&self, raw: &[u8]) -> Result<Vec<u8>, WirespecError> {
        match self {
            StandardFormat::Json => Json.read_bytes(raw),
            StandardFormat::Form => Form.read_bytes(raw),
            StandardFormat::Multipart => Multipart.read_bytes(raw),
            StandardFormat::OctetStream => OctetStream.read_bytes(raw),
        }
    }
}

impl<F: Format> BodySerializer for F {
    fn serialize_body<T: Serialize + 'static>(&self, body: &T, _: TypeId) -> Vec<u8> {
        let any: &dyn Any = body;
        if let Some(bytes) = any.downcast_ref::<Vec<u8>>() {
            self.write_bytes(bytes)
        } else if let Some(bytes) = any.downcast_ref::<Option<Vec<u8>>>() {
            bytes
                .as_ref()
                .map(|bytes| self.write_bytes(bytes))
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
            *bytes = Some(self.read_bytes(raw)?);
        } else if let Some(bytes) = any.downcast_mut::<Option<Option<Vec<u8>>>>() {
            *bytes = Some(if raw.is_empty() {
                None
            } else {
                Some(self.read_bytes(raw)?)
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

fn utf8(raw: &[u8]) -> Result<String, WirespecError> {
    String::from_utf8(raw.to_vec()).map_err(invalid)
}

pub(crate) fn invalid(error: impl Display) -> WirespecError {
    WirespecError::Deserialization(error.to_string())
}
