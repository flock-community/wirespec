# wirespec-serde

The library for the Rust code that [Wirespec](https://wirespec.io) generates with the `RustSerde` extension. It has:

- the shared types the generated code refers to, such as `Serialization` and `RawRequest`;
- the formats `Json`, `Form`, `Multipart` and `OctetStream`, which read and write every body with
  [serde](https://serde.rs);
- `ContentTypeSerializationResolver`, which chooses the serialization of a message by its `Content-Type` and `Accept`
  headers.

Use the version of Wirespec you generate with:

```toml
[dependencies]
wirespec-serde = "<version>"
```

See the [documentation](https://wirespec.io/docs/integration/rust-serde#the-library) for how to use it with the
generated code.
