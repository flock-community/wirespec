use std::any::TypeId;
use std::collections::HashMap;
pub trait Model {}
pub trait Shape: Model {
    fn validate(&self) -> Vec<String>;
}
pub trait Enum: Sized {
    fn label(&self) -> &str;
    fn from_label(s: &str) -> Option<Self>;
}
pub trait Refined<T> {
    fn value(&self) -> &T;
    fn validate(&self) -> bool;
}
pub trait Endpoint {}
pub trait Channel {}
pub trait Rpc {}
pub trait Path {}
pub trait Queries {}
pub trait Headers {}
pub trait Handler {}
pub trait Call {}
#[derive(Debug, Clone, Default, PartialEq)]
pub enum Method {
    #[default]
    GET,
    PUT,
    POST,
    DELETE,
    OPTIONS,
    HEAD,
    PATCH,
    TRACE,
}
pub trait Request<T> {
    fn path(&self) -> &dyn Path;
    fn method(&self) -> &Method;
    fn queries(&self) -> &dyn Queries;
    fn headers(&self) -> &dyn RequestHeaders;
    fn body(&self) -> &T;
}
pub trait RequestHeaders: Headers {}
pub trait Response<T> {
    fn status(&self) -> i32;
    fn headers(&self) -> &dyn ResponseHeaders;
    fn body(&self) -> &T;
}
pub trait ResponseHeaders: Headers {}
pub trait BodySerializer {
    fn serialize_body<T: serde::Serialize + 'static>(&self, t: &T, r#type: TypeId) -> Vec<u8>;
}
pub trait BodyDeserializer {
    fn deserialize_body<T: serde::de::DeserializeOwned + 'static>(&self, raw: &[u8], r#type: TypeId) -> Result<T, WirespecError>;
}
pub trait BodySerialization: BodySerializer + BodyDeserializer {}
pub trait PathSerializer {
    fn serialize_path<T: std::fmt::Display>(&self, t: &T, r#type: TypeId) -> String;
}
pub trait PathDeserializer {
    fn deserialize_path<T: std::str::FromStr>(&self, raw: &str, r#type: TypeId) -> Result<T, WirespecError> where T::Err: std::fmt::Debug;
}
pub trait PathSerialization: PathSerializer + PathDeserializer {}
pub trait ParamSerializer {
    fn serialize_param<T: std::fmt::Display>(&self, value: &T, r#type: TypeId) -> String;
}
pub trait ParamDeserializer {
    fn deserialize_param<T: std::str::FromStr>(&self, value: &str, r#type: TypeId) -> Result<T, WirespecError> where T::Err: std::fmt::Debug;
}
pub trait ParamSerialization: ParamSerializer + ParamDeserializer {}
pub trait Serializer: BodySerializer + PathSerializer + ParamSerializer {}
pub trait Deserializer: BodyDeserializer + PathDeserializer + ParamDeserializer {}
pub trait Serialization: Serializer + Deserializer {}
#[derive(Debug, Clone, PartialEq)]
pub struct RawRequest {
    pub method: String,
    pub path: Vec<String>,
    pub queries: std::collections::HashMap<String, Vec<String>>,
    pub headers: std::collections::HashMap<String, Vec<String>>,
    pub body: Option<Vec<u8>>,
}
#[derive(Debug, Clone, PartialEq)]
pub struct RawResponse {
    pub status_code: i32,
    pub headers: std::collections::HashMap<String, Vec<String>>,
    pub body: Option<Vec<u8>>,
}
pub trait Transportation {
    fn transport(&self, request: &RawRequest) -> impl std::future::Future<Output = Result<RawResponse, WirespecError>> + Send;
}
pub type Annotations = Vec<HashMap<String, Box<dyn std::any::Any>>>;
pub trait GeneratorField<T> {
    fn generate(&self, generator: &impl Generator, path: Vec<String>) -> T;
}
pub struct GeneratorFieldString {
    pub regex: Option<String>,
    pub annotations: Annotations,
}
pub struct GeneratorFieldInteger64 {
    pub min: Option<i64>,
    pub max: Option<i64>,
    pub annotations: Annotations,
}
pub struct GeneratorFieldInteger32 {
    pub min: Option<i32>,
    pub max: Option<i32>,
    pub annotations: Annotations,
}
pub struct GeneratorFieldNumber64 {
    pub min: Option<f64>,
    pub max: Option<f64>,
    pub annotations: Annotations,
}
pub struct GeneratorFieldNumber32 {
    pub min: Option<f32>,
    pub max: Option<f32>,
    pub annotations: Annotations,
}
pub struct GeneratorFieldBoolean {
    pub annotations: Annotations,
}
pub struct GeneratorFieldBytes {
    pub annotations: Annotations,
}
pub struct GeneratorFieldEnum {
    pub values: Vec<String>,
    pub annotations: Annotations,
    pub r#type: TypeId,
}
pub struct GeneratorFieldUnion {
    pub variants: Vec<String>,
    pub annotations: Annotations,
    pub r#type: TypeId,
}
pub struct GeneratorFieldArray<'a, T> {
    pub generate: Box<dyn Fn(Vec<String>) -> T + 'a>,
}
pub struct GeneratorFieldNullable<'a, T> {
    pub generate: Box<dyn Fn(Vec<String>) -> T + 'a>,
}
pub struct GeneratorFieldDict<'a, T> {
    pub generate: Box<dyn Fn(Vec<String>) -> T + 'a>,
}
pub struct GeneratorFieldShape<'a, T> {
    pub annotations: HashMap<String, Annotations>,
    pub generate: Box<dyn Fn(Vec<String>) -> T + 'a>,
    pub r#type: TypeId,
}
impl GeneratorField<String> for GeneratorFieldString {
    fn generate(&self, generator: &impl Generator, path: Vec<String>) -> String {
        generator.generate_string(path, self)
    }
}
impl GeneratorField<i64> for GeneratorFieldInteger64 {
    fn generate(&self, generator: &impl Generator, path: Vec<String>) -> i64 {
        generator.generate_integer64(path, self)
    }
}
impl GeneratorField<i32> for GeneratorFieldInteger32 {
    fn generate(&self, generator: &impl Generator, path: Vec<String>) -> i32 {
        generator.generate_integer32(path, self)
    }
}
impl GeneratorField<f64> for GeneratorFieldNumber64 {
    fn generate(&self, generator: &impl Generator, path: Vec<String>) -> f64 {
        generator.generate_number64(path, self)
    }
}
impl GeneratorField<f32> for GeneratorFieldNumber32 {
    fn generate(&self, generator: &impl Generator, path: Vec<String>) -> f32 {
        generator.generate_number32(path, self)
    }
}
impl GeneratorField<bool> for GeneratorFieldBoolean {
    fn generate(&self, generator: &impl Generator, path: Vec<String>) -> bool {
        generator.generate_boolean(path, self)
    }
}
impl GeneratorField<Vec<u8>> for GeneratorFieldBytes {
    fn generate(&self, generator: &impl Generator, path: Vec<String>) -> Vec<u8> {
        generator.generate_bytes(path, self)
    }
}
impl GeneratorField<String> for GeneratorFieldEnum {
    fn generate(&self, generator: &impl Generator, path: Vec<String>) -> String {
        generator.generate_enum(path, self)
    }
}
impl GeneratorField<String> for GeneratorFieldUnion {
    fn generate(&self, generator: &impl Generator, path: Vec<String>) -> String {
        generator.generate_union(path, self)
    }
}
impl<'a, T> GeneratorField<Vec<T>> for GeneratorFieldArray<'a, T> {
    fn generate(&self, generator: &impl Generator, path: Vec<String>) -> Vec<T> {
        generator.generate_array(path, self)
    }
}
impl<'a, T> GeneratorField<Option<T>> for GeneratorFieldNullable<'a, T> {
    fn generate(&self, generator: &impl Generator, path: Vec<String>) -> Option<T> {
        generator.generate_nullable(path, self)
    }
}
impl<'a, T> GeneratorField<HashMap<String, T>> for GeneratorFieldDict<'a, T> {
    fn generate(&self, generator: &impl Generator, path: Vec<String>) -> HashMap<String, T> {
        generator.generate_dict(path, self)
    }
}
impl<'a, T> GeneratorField<T> for GeneratorFieldShape<'a, T> {
    fn generate(&self, generator: &impl Generator, path: Vec<String>) -> T {
        generator.generate_shape(path, self)
    }
}
// A field of type `Any` is generated as a string.
impl GeneratorField<AnyValue> for GeneratorFieldString {
    fn generate(&self, generator: &impl Generator, path: Vec<String>) -> AnyValue {
        AnyValue::new(generator.generate_string(path, self))
    }
}
pub trait Generator: Sized {
    fn generate_string(&self, path: Vec<String>, field: &GeneratorFieldString) -> String;
    fn generate_integer64(&self, path: Vec<String>, field: &GeneratorFieldInteger64) -> i64;
    fn generate_integer32(&self, path: Vec<String>, field: &GeneratorFieldInteger32) -> i32;
    fn generate_number64(&self, path: Vec<String>, field: &GeneratorFieldNumber64) -> f64;
    fn generate_number32(&self, path: Vec<String>, field: &GeneratorFieldNumber32) -> f32;
    fn generate_boolean(&self, path: Vec<String>, field: &GeneratorFieldBoolean) -> bool;
    fn generate_bytes(&self, path: Vec<String>, field: &GeneratorFieldBytes) -> Vec<u8>;
    fn generate_enum(&self, path: Vec<String>, field: &GeneratorFieldEnum) -> String;
    fn generate_union(&self, path: Vec<String>, field: &GeneratorFieldUnion) -> String;
    fn generate_array<T>(&self, path: Vec<String>, field: &GeneratorFieldArray<T>) -> Vec<T>;
    fn generate_nullable<T>(&self, path: Vec<String>, field: &GeneratorFieldNullable<T>) -> Option<T>;
    fn generate_dict<T>(&self, path: Vec<String>, field: &GeneratorFieldDict<T>) -> HashMap<String, T>;
    fn generate_shape<T>(&self, path: Vec<String>, field: &GeneratorFieldShape<T>) -> T;
    fn generate<T>(&self, path: Vec<String>, field: impl GeneratorField<T>) -> T {
        field.generate(self, path)
    }
}
#[derive(Debug, Clone)]
pub struct AnyValue(pub std::sync::Arc<dyn std::any::Any + Send + Sync>);
impl AnyValue {
    pub fn new<T: std::any::Any + Send + Sync>(value: T) -> Self {
        AnyValue(std::sync::Arc::new(value))
    }
    pub fn downcast_ref<T: std::any::Any>(&self) -> Option<&T> {
        self.0.downcast_ref::<T>()
    }
}
impl Default for AnyValue {
    fn default() -> Self {
        AnyValue::new(())
    }
}
impl PartialEq for AnyValue {
    fn eq(&self, other: &Self) -> bool {
        std::sync::Arc::ptr_eq(&self.0, &other.0)
    }
}
#[derive(Debug, Clone, PartialEq)]
pub enum WirespecError {
    MissingPathSegment(usize),
    MissingParameter(String),
    MissingBody,
    UnexpectedStatus(RawResponse),
    Deserialization(String),
    Transport(String),
}
impl std::fmt::Display for WirespecError {
    fn fmt(&self, f: &mut std::fmt::Formatter) -> std::fmt::Result {
        match self {
            WirespecError::MissingPathSegment(index) => write!(f, "Path segment {} is missing", index),
            WirespecError::MissingParameter(name) => write!(f, "Parameter {} is missing", name),
            WirespecError::MissingBody => write!(f, "Body is missing"),
            WirespecError::UnexpectedStatus(response) => write!(f, "Cannot match response with status: {}", response.status_code),
            WirespecError::Deserialization(message) => write!(f, "Cannot deserialize: {}", message),
            WirespecError::Transport(message) => write!(f, "Cannot transport: {}", message),
        }
    }
}
impl std::error::Error for WirespecError {}
pub fn parameters(entries: HashMap<String, Option<Vec<String>>>) -> HashMap<String, Vec<String>> {
    entries.into_iter().filter_map(|(name, values)| values.map(|values| (name, values))).collect()
}
pub fn write_param<T: std::fmt::Display + 'static>(value: &T, serialization: &impl ParamSerializer) -> Vec<String> {
    write_params(std::slice::from_ref(value), serialization)
}
pub fn write_params<T: std::fmt::Display + 'static>(values: &[T], serialization: &impl ParamSerializer) -> Vec<String> {
    values.iter().map(|value| serialization.serialize_param(value, TypeId::of::<T>())).collect()
}
pub fn write_body_param<T: serde::Serialize + 'static>(value: &T, serialization: &impl BodySerializer) -> Vec<String> {
    write_body_params(std::slice::from_ref(value), serialization)
}
pub fn write_body_params<T: serde::Serialize + 'static>(values: &[T], serialization: &impl BodySerializer) -> Vec<String> {
    values.iter().map(|value| String::from_utf8_lossy(&serialization.serialize_body(value, TypeId::of::<T>())).into_owned()).collect()
}
pub fn present<V: AsRef<[String]>>(values: Option<V>) -> Option<V> {
    values.filter(|values| !values.as_ref().is_empty())
}
pub fn read_param<T: std::str::FromStr + 'static>(values: &[String], serialization: &impl ParamDeserializer, name: impl AsRef<str>) -> Result<T, WirespecError> where T::Err: std::fmt::Debug {
    serialization.deserialize_param(first_value(values, &name)?, TypeId::of::<T>()).map_err(|error| named(error, &name))
}
pub fn read_params<T: std::str::FromStr + 'static>(values: &[String], serialization: &impl ParamDeserializer, name: impl AsRef<str>) -> Result<Vec<T>, WirespecError> where T::Err: std::fmt::Debug {
    values.iter().map(|value| serialization.deserialize_param(value, TypeId::of::<T>()).map_err(|error| named(error, &name))).collect()
}
pub fn read_body_param<T: serde::de::DeserializeOwned + 'static>(values: &[String], serialization: &impl BodyDeserializer, name: impl AsRef<str>) -> Result<T, WirespecError> {
    serialization.deserialize_body(first_value(values, &name)?.as_bytes(), TypeId::of::<T>()).map_err(|error| named(error, &name))
}
pub fn read_body_params<T: serde::de::DeserializeOwned + 'static>(values: &[String], serialization: &impl BodyDeserializer, name: impl AsRef<str>) -> Result<Vec<T>, WirespecError> {
    values.iter().map(|value| serialization.deserialize_body(value.as_bytes(), TypeId::of::<T>()).map_err(|error| named(error, &name))).collect()
}
fn first_value<'a>(values: &'a [String], name: &impl AsRef<str>) -> Result<&'a str, WirespecError> {
    values.first().map(String::as_str).ok_or_else(|| WirespecError::MissingParameter(String::from(name.as_ref())))
}
fn named(error: WirespecError, name: &impl AsRef<str>) -> WirespecError {
    match error {
        WirespecError::Deserialization(message) => WirespecError::Deserialization(format!("parameter {}: {}", name.as_ref(), message)),
        error => error,
    }
}
pub trait Server {
    type Req;
    type Res;
    fn path_template(&self) -> &'static str;
    fn method(&self) -> Method;
}
pub fn encode_path_segment(segment: impl AsRef<str>) -> String {
    segment.as_ref().bytes().map(|byte| match byte {
        b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'.' | b'_' | b'~' => char::from(byte).to_string(),
        _ => format!("%{:02X}", byte),
    }).collect()
}
pub fn decode_path_segment(segment: impl AsRef<str>) -> Result<String, WirespecError> {
    let invalid = || WirespecError::Deserialization(format!("{} is not a percent-encoded path segment", segment.as_ref()));
    let hex = |byte: Option<u8>| byte.and_then(|byte| char::from(byte).to_digit(16)).ok_or_else(invalid);
    let mut bytes = segment.as_ref().bytes();
    let mut decoded = Vec::new();
    while let Some(byte) = bytes.next() {
        decoded.push(if byte == b'%' { (hex(bytes.next())? * 16 + hex(bytes.next())?) as u8 } else { byte });
    }
    String::from_utf8(decoded).map_err(|_| invalid())
}
pub mod bytes_as_base64 {
    use std::collections::HashMap;
    /// `Bytes`, or a nullable, list or dict of them. A binary data format gets the bytes as they are.
    pub trait Base64: Sized {
        fn write<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error>;
        fn read<'de, D: serde::Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error>;
    }
    pub fn serialize<T: Base64, S: serde::Serializer>(value: &T, serializer: S) -> Result<S::Ok, S::Error> {
        value.write(serializer)
    }
    pub fn deserialize<'de, T: Base64, D: serde::Deserializer<'de>>(deserializer: D) -> Result<T, D::Error> {
        T::read(deserializer)
    }
    struct Written<'a, T>(&'a T);
    impl<T: Base64> serde::Serialize for Written<'_, T> {
        fn serialize<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
            self.0.write(serializer)
        }
    }
    struct Read<T>(T);
    impl<'de, T: Base64> serde::Deserialize<'de> for Read<T> {
        fn deserialize<D: serde::Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
            T::read(deserializer).map(Read)
        }
    }
    struct Binary;
    impl<'de> serde::de::Visitor<'de> for Binary {
        type Value = Vec<u8>;
        fn expecting(&self, formatter: &mut std::fmt::Formatter) -> std::fmt::Result {
            formatter.write_str("bytes")
        }
        fn visit_bytes<E: serde::de::Error>(self, bytes: &[u8]) -> Result<Vec<u8>, E> {
            Ok(bytes.to_vec())
        }
        fn visit_byte_buf<E: serde::de::Error>(self, bytes: Vec<u8>) -> Result<Vec<u8>, E> {
            Ok(bytes)
        }
    }
    impl Base64 for Vec<u8> {
        fn write<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
            if serializer.is_human_readable() { serializer.serialize_str(&encode(self)) } else { serializer.serialize_bytes(self) }
        }
        fn read<'de, D: serde::Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
            if !deserializer.is_human_readable() {
                return deserializer.deserialize_byte_buf(Binary);
            }
            decode(&<String as serde::Deserialize>::deserialize(deserializer)?).ok_or_else(|| serde::de::Error::custom("not a base64 string"))
        }
    }
    impl<T: Base64> Base64 for Option<T> {
        fn write<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
            serde::Serialize::serialize(&self.as_ref().map(Written), serializer)
        }
        fn read<'de, D: serde::Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
            <Option<Read<T>> as serde::Deserialize>::deserialize(deserializer).map(|value| value.map(|read| read.0))
        }
    }
    impl<T: Base64> Base64 for Vec<T> {
        fn write<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
            serializer.collect_seq(self.iter().map(Written))
        }
        fn read<'de, D: serde::Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
            <Vec<Read<T>> as serde::Deserialize>::deserialize(deserializer).map(|values| values.into_iter().map(|read| read.0).collect())
        }
    }
    impl<T: Base64> Base64 for HashMap<String, T> {
        fn write<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
            serializer.collect_map(self.iter().map(|(key, value)| (key, Written(value))))
        }
        fn read<'de, D: serde::Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
            <HashMap<String, Read<T>> as serde::Deserialize>::deserialize(deserializer).map(|values| values.into_iter().map(|(key, read)| (key, read.0)).collect())
        }
    }
    const ALPHABET: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    pub fn encode(bytes: &[u8]) -> String {
        bytes.chunks(3).flat_map(|chunk| {
            let bits = chunk.iter().zip([16, 8, 0]).fold(0, |bits, (byte, shift)| bits | u32::from(*byte) << shift);
            [18, 12, 6, 0].into_iter().enumerate().map(move |(index, shift)| {
                if index <= chunk.len() { char::from(ALPHABET[(bits >> shift) as usize & 63]) } else { '=' }
            })
        }).collect()
    }
    pub fn decode(text: &str) -> Option<Vec<u8>> {
        let digits = text.trim_end_matches('=');
        if text.len() % 4 != 0 || text.len() - digits.len() > 2 {
            return None;
        }
        digits.as_bytes().chunks(4).map(|chunk| {
            let bits = chunk.iter().zip([18, 12, 6, 0]).try_fold(0, |bits, (digit, shift)| Some(bits | value(*digit)? << shift))?;
            Some(bits.to_be_bytes()[1..chunk.len()].to_vec())
        }).collect::<Option<Vec<_>>>().map(|chunks| chunks.concat())
    }
    fn value(digit: u8) -> Option<u32> {
        match digit {
            b'A'..=b'Z' => Some(digit - b'A'),
            b'a'..=b'z' => Some(digit - b'a' + 26),
            b'0'..=b'9' => Some(digit - b'0' + 52),
            b'+' => Some(62),
            b'/' => Some(63),
            _ => None,
        }.map(u32::from)
    }
}
