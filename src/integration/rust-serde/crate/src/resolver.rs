use std::cmp::Reverse;
use std::collections::HashMap;

use crate::StandardFormat;
use crate::multipart::boundary;
use crate::wirespec::{RawRequest, RawResponse, Serialization};

/// A serialization and the content type it reads and writes, such as `application/json`.
pub struct ContentSerialization<'a, S> {
    pub content_type: &'a str,
    pub serialization: &'a S,
}

impl<S> ContentSerialization<'_, S> {
    /// Names the content type of the body this serialization wrote. A `Content-Type` the contract declares is kept.
    pub fn label(&self, mut response: RawResponse) -> RawResponse {
        self.label_headers(&mut response.headers, response.body.as_deref());
        response
    }

    /// Like [`label`](Self::label), for the request a client sends.
    pub fn label_request(&self, mut request: RawRequest) -> RawRequest {
        self.label_headers(&mut request.headers, request.body.as_deref());
        request
    }

    fn label_headers(&self, headers: &mut HashMap<String, Vec<String>>, body: Option<&[u8]>) {
        if let Some(body) = body
            && values(headers, "Content-Type").next().is_none()
        {
            headers.insert("Content-Type".to_string(), vec![self.content_type_of(body)]);
        }
    }

    /// A multipart body has its own boundary, and is JSON when it could not be written in parts.
    fn content_type_of(&self, body: &[u8]) -> String {
        if media_type(self.content_type) != "multipart/form-data" {
            return self.content_type.to_string();
        }
        boundary(body).map_or_else(
            || "application/json".to_string(),
            |boundary| format!("multipart/form-data; boundary={boundary}"),
        )
    }
}

/// Chooses the serialization of a message from the raw message, so one API can serve several content types. The
/// generated code takes the serialization it is given: a server or client asks the resolver which one to give it.
///
/// The serialization traits have generic methods, so they are not object safe: a resolver cannot hand out a
/// `&dyn Serialization`. It hands out one type, its `Serialization`, which can be an enum over the formats.
pub trait SerializationResolver {
    type Serialization: Serialization;

    /// The serialization a client writes its requests with: no raw request exists before they are written.
    fn write_request(&self) -> ContentSerialization<'_, Self::Serialization>;
    /// The serialization a server reads `request` with, such as by its `Content-Type`.
    fn read_request(&self, request: &RawRequest) -> ContentSerialization<'_, Self::Serialization>;
    /// The serialization a server writes its response to `request` with, such as by its `Accept`.
    fn write_response(&self, request: &RawRequest)
    -> ContentSerialization<'_, Self::Serialization>;
    /// The serialization a client reads `response` with, such as by its `Content-Type`.
    fn read_response(
        &self,
        response: &RawResponse,
    ) -> ContentSerialization<'_, Self::Serialization>;
}

/// Resolves by the `Content-Type` and `Accept` headers. The first serialization is the default: a client writes with
/// it, and it reads and writes every message whose headers name no content type of the others.
pub struct ContentTypeSerializationResolver<S> {
    serializations: Vec<(String, S)>,
}

/// Every format of this library, with JSON as the default.
impl Default for ContentTypeSerializationResolver<StandardFormat> {
    fn default() -> Self {
        ContentTypeSerializationResolver::new(("application/json", StandardFormat::Json))
            .with("application/x-www-form-urlencoded", StandardFormat::Form)
            .with("multipart/form-data", StandardFormat::Multipart)
            .with("application/octet-stream", StandardFormat::OctetStream)
    }
}

impl<S: Serialization> ContentTypeSerializationResolver<S> {
    pub fn new(default: (impl Into<String>, S)) -> Self {
        ContentTypeSerializationResolver {
            serializations: vec![(default.0.into(), default.1)],
        }
    }

    pub fn with(mut self, content_type: impl Into<String>, serialization: S) -> Self {
        self.serializations
            .push((content_type.into(), serialization));
        self
    }

    fn at(&self, index: usize) -> ContentSerialization<'_, S> {
        let (content_type, serialization) = &self.serializations[index];
        ContentSerialization {
            content_type,
            serialization,
        }
    }

    fn by_content_type(
        &self,
        headers: &HashMap<String, Vec<String>>,
    ) -> ContentSerialization<'_, S> {
        let index = values(headers, "Content-Type")
            .next()
            .map(media_type)
            .and_then(|wanted| {
                self.serializations
                    .iter()
                    .position(|(offered, _)| media_type(offered) == wanted)
            })
            .unwrap_or(0);
        self.at(index)
    }
}

impl<S: Serialization> SerializationResolver for ContentTypeSerializationResolver<S> {
    type Serialization = S;

    fn write_request(&self) -> ContentSerialization<'_, S> {
        self.at(0)
    }

    fn read_request(&self, request: &RawRequest) -> ContentSerialization<'_, S> {
        self.by_content_type(&request.headers)
    }

    fn write_response(&self, request: &RawRequest) -> ContentSerialization<'_, S> {
        let ranges: Vec<MediaRange> = values(&request.headers, "Accept")
            .flat_map(|value| value.split(','))
            .filter(|range| !range.trim().is_empty())
            .enumerate()
            .map(|(position, range)| MediaRange::parse(range, position))
            .collect();
        let index = self
            .serializations
            .iter()
            .enumerate()
            .filter_map(|(index, (offered, _))| {
                range_of(&ranges, &media_type(offered)).map(|range| (index, range))
            })
            .filter(|(_, range)| range.quality > 0.0)
            // The highest quality wins, then the range the header lists first, then the order of the resolver.
            .min_by(|(_, a), (_, b)| {
                b.quality
                    .total_cmp(&a.quality)
                    .then(a.position.cmp(&b.position))
            })
            .map(|(index, _)| index)
            .unwrap_or(0);
        self.at(index)
    }

    fn read_response(&self, response: &RawResponse) -> ContentSerialization<'_, S> {
        self.by_content_type(&response.headers)
    }
}

/// A media range of an `Accept` header, such as `text/html;q=0.8`, and where the header lists it.
struct MediaRange {
    media_type: String,
    quality: f64,
    position: usize,
}

impl MediaRange {
    fn parse(value: &str, position: usize) -> Self {
        let mut parts = value.split(';').map(str::trim);
        let media_type = parts.next().unwrap_or_default().to_ascii_lowercase();
        let quality = parts
            .find_map(|parameter| parameter.strip_prefix("q="))
            .and_then(|q| q.parse().ok())
            .unwrap_or(1.0);
        MediaRange {
            media_type,
            quality,
            position,
        }
    }

    fn specificity(&self) -> u8 {
        match self.media_type.as_str() {
            "*/*" => 0,
            range if range.ends_with("/*") => 1,
            _ => 2,
        }
    }

    fn matches(&self, media_type: &str) -> bool {
        self.media_type == "*/*"
            || self.media_type == media_type
            || self
                .media_type
                .strip_suffix('*')
                .is_some_and(|prefix| prefix.ends_with('/') && media_type.starts_with(prefix))
    }
}

/// The most specific matching range sets the quality, so `application/xml;q=0` refuses XML even when the header
/// also accepts every type (RFC 9110, section 12.5.1).
fn range_of<'a>(ranges: &'a [MediaRange], media_type: &str) -> Option<&'a MediaRange> {
    ranges
        .iter()
        .filter(|range| range.matches(media_type))
        .min_by_key(|range| Reverse(range.specificity()))
}

/// The media type without its parameters, such as `application/json` for `application/json; charset=utf-8`.
fn media_type(content_type: &str) -> String {
    content_type
        .split(';')
        .next()
        .unwrap_or_default()
        .trim()
        .to_ascii_lowercase()
}

/// Header names are case-insensitive (RFC 9110).
fn values<'a>(
    headers: &'a HashMap<String, Vec<String>>,
    name: &'a str,
) -> impl Iterator<Item = &'a str> {
    headers
        .iter()
        .filter(move |(key, _)| key.eq_ignore_ascii_case(name))
        .flat_map(|(_, values)| values.iter().map(String::as_str))
}
