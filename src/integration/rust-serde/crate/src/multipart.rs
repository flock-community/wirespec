use std::collections::BTreeMap;
use std::hash::{BuildHasher, RandomState};

use ciborium::Value;
use memchr::memmem;
use serde::de::value::{MapDeserializer, SeqDeserializer};
use serde::de::{DeserializeOwned, Deserializer, Error, IntoDeserializer, Visitor};
use serde::{Serialize, forward_to_deserialize_any};

use crate::format::{Format, Json, invalid};
use crate::wirespec::WirespecError;

/// `multipart/form-data`: every field of a type is a part, as the Spring integration reads them. A field of type `Bytes`
/// is a file with its bytes as they are, and any other field is JSON. An absent field has no part. Any other body, such
/// as a list, is written as JSON.
///
/// Reading also accepts a part that is not JSON, such as the text field of an HTML form, and a list as a repeated part.
///
/// The boundary between the parts belongs in the `Content-Type` header: [`ContentSerialization`] adds it when it labels
/// the message. Reading takes the boundary from the first line of the body.
///
/// [`ContentSerialization`]: crate::ContentSerialization
pub struct Multipart;

impl Format for Multipart {
    fn write<T: Serialize>(&self, body: &T) -> Vec<u8> {
        parts_of(body).map_or_else(|| Json.write(body), |parts| join(&parts))
    }

    fn read<T: DeserializeOwned>(&self, raw: &[u8]) -> Result<T, WirespecError> {
        let parts = split(raw).ok_or_else(|| invalid("not a multipart body"))?;
        let mut fields: BTreeMap<String, Field> = BTreeMap::new();
        for part in parts {
            let name = part.name.clone();
            fields.entry(name).or_default().0.push(part);
        }
        let fields = MapDeserializer::<_, serde_json::Error>::new(fields.into_iter());
        serde_path_to_error::deserialize(fields).map_err(invalid)
    }

    fn write_bytes(&self, bytes: &[u8]) -> Vec<u8> {
        Json.write_bytes(bytes)
    }

    fn read_bytes(&self, raw: &[u8]) -> Result<Vec<u8>, WirespecError> {
        Json.read_bytes(raw)
    }
}

const JSON: &str = "application/json";
const OCTET_STREAM: &str = "application/octet-stream";

struct Part<C> {
    name: String,
    json: bool,
    content: C,
}

/// The parts of a body that is a type. CBOR is a binary format, so it tells `Bytes` from a string; JSON has the text of
/// the other fields.
fn parts_of<T: Serialize>(body: &T) -> Option<Vec<Part<Vec<u8>>>> {
    let fields = Value::serialized(body).ok()?.into_map().ok()?;
    let json = serde_json::to_value(body).ok()?;
    fields
        .into_iter()
        .filter(|(_, value)| !value.is_null())
        .map(|(name, value)| {
            let name = name.into_text().ok()?;
            let (json, content) = match value {
                Value::Bytes(bytes) => (false, bytes),
                _ => (true, Json.write(json.get(&name)?)),
            };
            Some(Part {
                name,
                json,
                content,
            })
        })
        .collect()
}

fn join(parts: &[Part<Vec<u8>>]) -> Vec<u8> {
    let boundary = unused_boundary(parts);
    let mut body = Vec::new();
    for part in parts {
        // Spring only hands a part with a file name to the integration, so a JSON part has one too.
        let name = escaped(&part.name);
        let content_type = if part.json { JSON } else { OCTET_STREAM };
        body.extend_from_slice(
            format!(
                "--{boundary}\r\nContent-Disposition: form-data; name=\"{name}\"; filename=\"{name}\"\r\nContent-Type: {content_type}\r\n\r\n"
            )
            .as_bytes(),
        );
        body.extend_from_slice(&part.content);
        body.extend_from_slice(b"\r\n");
    }
    body.extend_from_slice(format!("--{boundary}--\r\n").as_bytes());
    body
}

/// A boundary inside a file would end its part, so whoever supplies the file could add parts of their own.
fn unused_boundary(parts: &[Part<Vec<u8>>]) -> String {
    let random = RandomState::new();
    (0u64..)
        .map(|attempt| format!("wirespec-{:016x}", random.hash_one(attempt)))
        .find(|boundary| {
            parts
                .iter()
                .all(|part| memmem::find(&part.content, boundary.as_bytes()).is_none())
        })
        .expect("a body does not contain every boundary")
}

/// As browsers write a name (WHATWG HTML, multipart/form-data encoding algorithm).
fn escaped(name: &str) -> String {
    name.replace('"', "%22")
        .replace('\r', "%0D")
        .replace('\n', "%0A")
}

fn unescaped(name: &str) -> String {
    name.replace("%22", "\"")
        .replace("%0D", "\r")
        .replace("%0A", "\n")
}

/// The boundary in the first line of a multipart body. A body without parts only has the closing line.
pub(crate) fn boundary(raw: &[u8]) -> Option<&str> {
    let end = memmem::find(raw, b"\r\n").unwrap_or(raw.len());
    let line = std::str::from_utf8(&raw[..end]).ok()?;
    let boundary = line.trim_end().strip_prefix("--")?;
    if raw[end..].trim_ascii().is_empty() {
        boundary.strip_suffix("--")
    } else {
        Some(boundary)
    }
    .filter(|boundary| !boundary.is_empty())
}

fn split(raw: &[u8]) -> Option<Vec<Part<&[u8]>>> {
    let boundary = boundary(raw)?;
    let delimiter = format!("\r\n--{boundary}");
    let mut parts = Vec::new();
    let mut rest = &raw[delimiter.len() - 2..];
    while !rest.starts_with(b"--") {
        let part = after_line(rest)?;
        let end = memmem::find(part, delimiter.as_bytes())?;
        parts.push(parse_part(&part[..end])?);
        rest = &part[end + delimiter.len()..];
    }
    Some(parts)
}

/// What follows a boundary, whose line can end in spaces (RFC 2046, section 5.1.1).
fn after_line(raw: &[u8]) -> Option<&[u8]> {
    let spaces = raw
        .iter()
        .take_while(|byte| matches!(byte, b' ' | b'\t'))
        .count();
    raw[spaces..].strip_prefix(b"\r\n")
}

fn parse_part(raw: &[u8]) -> Option<Part<&[u8]>> {
    let end = memmem::find(raw, b"\r\n\r\n")?;
    let headers = String::from_utf8_lossy(&raw[..end]);
    let header = |wanted: &str| {
        headers.split("\r\n").find_map(|line| {
            line.split_once(':')
                .filter(|(name, _)| name.trim().eq_ignore_ascii_case(wanted))
                .map(|(_, value)| value.trim())
        })
    };
    Some(Part {
        name: parameter(header("Content-Disposition")?, "name").map(|name| unescaped(&name))?,
        json: header("Content-Type")
            .and_then(|value| value.split(';').next())
            .is_some_and(|value| value.trim().eq_ignore_ascii_case(JSON)),
        content: &raw[end + 4..],
    })
}

/// A parameter of a header, such as `name` in `form-data; name="a;b"`.
fn parameter(header: &str, wanted: &str) -> Option<String> {
    let mut rest = header.split_once(';')?.1;
    loop {
        let (name, value) = rest.split_once('=')?;
        let (value, after) = match value.trim_start().strip_prefix('"') {
            Some(quoted) => {
                let (value, after) = quoted.split_once('"')?;
                (value, after.split_once(';').map(|(_, after)| after))
            }
            None => match value.split_once(';') {
                Some((value, after)) => (value.trim(), Some(after)),
                None => (value.trim(), None),
            },
        };
        if name.trim().eq_ignore_ascii_case(wanted) {
            return Some(value.to_string());
        }
        rest = after?;
    }
}

/// The parts with the same name: one for most fields, and any number for a list.
#[derive(Default)]
struct Field<'de>(Vec<Part<&'de [u8]>>);

impl<'de> Field<'de> {
    /// Like the Spring integration, a field that is not a list takes the first part.
    fn first(self) -> Result<Part<&'de [u8]>, serde_json::Error> {
        self.0
            .into_iter()
            .next()
            .ok_or_else(|| Error::custom("no part"))
    }
}

impl<'de> IntoDeserializer<'de, serde_json::Error> for Field<'de> {
    type Deserializer = Self;

    fn into_deserializer(self) -> Self {
        self
    }
}

macro_rules! as_json {
    ($($method:ident($($argument:ident: $type:ty),*))*) => {$(
        fn $method<V: Visitor<'de>>(self, $($argument: $type,)* visitor: V) -> Result<V::Value, Self::Error> {
            serde_json::Deserializer::from_slice(self.first()?.content).$method($($argument,)* visitor)
        }
    )*};
}

impl<'de> Deserializer<'de> for Field<'de> {
    type Error = serde_json::Error;

    fn is_human_readable(&self) -> bool {
        false
    }

    fn deserialize_any<V: Visitor<'de>>(self, visitor: V) -> Result<V::Value, Self::Error> {
        let part = self.first()?;
        if part.json {
            serde_json::Deserializer::from_slice(part.content).deserialize_any(visitor)
        } else {
            visitor.visit_borrowed_str(std::str::from_utf8(part.content).map_err(Error::custom)?)
        }
    }

    fn deserialize_byte_buf<V: Visitor<'de>>(self, visitor: V) -> Result<V::Value, Self::Error> {
        visitor.visit_borrowed_bytes(self.first()?.content)
    }

    fn deserialize_option<V: Visitor<'de>>(self, visitor: V) -> Result<V::Value, Self::Error> {
        match self.0.as_slice() {
            [part] if part.json && part.content == b"null" => visitor.visit_none(),
            _ => visitor.visit_some(self),
        }
    }

    fn deserialize_newtype_struct<V: Visitor<'de>>(
        self,
        _: &'static str,
        visitor: V,
    ) -> Result<V::Value, Self::Error> {
        visitor.visit_newtype_struct(self)
    }

    fn deserialize_seq<V: Visitor<'de>>(self, visitor: V) -> Result<V::Value, Self::Error> {
        match self.0.as_slice() {
            [part] if part.json && part.content.trim_ascii_start().starts_with(b"[") => {
                serde_json::Deserializer::from_slice(part.content).deserialize_seq(visitor)
            }
            _ => SeqDeserializer::new(self.0.into_iter().map(|part| Field(vec![part])))
                .deserialize_seq(visitor),
        }
    }

    as_json! {
        deserialize_bool() deserialize_unit()
        deserialize_i8() deserialize_i16() deserialize_i32() deserialize_i64() deserialize_i128()
        deserialize_u8() deserialize_u16() deserialize_u32() deserialize_u64() deserialize_u128()
        deserialize_f32() deserialize_f64()
        deserialize_map()
        deserialize_struct(name: &'static str, fields: &'static [&'static str])
        deserialize_enum(name: &'static str, variants: &'static [&'static str])
        deserialize_tuple(len: usize)
        deserialize_tuple_struct(name: &'static str, len: usize)
        deserialize_unit_struct(name: &'static str)
    }

    fn deserialize_ignored_any<V: Visitor<'de>>(self, visitor: V) -> Result<V::Value, Self::Error> {
        visitor.visit_unit()
    }

    forward_to_deserialize_any! { char str string bytes identifier }
}
