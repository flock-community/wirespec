//! What a Rust project needs besides the code Wirespec generates with the `RustSerde` extension: the shared types that
//! code refers to, the formats JSON, form, multipart form and octet stream, and a resolver that chooses the serialization of each message by its content type.

/// The shared types. This is the `wirespec.rs` that Wirespec generates with `--shared -e RustSerde`, so do not edit it:
/// after a change to the Rust emitter, copy the generated file. `RustSerdeExtensionTest` checks that they are equal.
#[allow(warnings)]
#[rustfmt::skip]
pub mod wirespec;

mod format;
mod multipart;
mod resolver;

pub use format::{Form, Format, Json, OctetStream, StandardFormat};
pub use multipart::Multipart;
pub use resolver::{ContentSerialization, ContentTypeSerializationResolver, SerializationResolver};
