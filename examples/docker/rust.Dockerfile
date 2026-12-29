FROM eclipse-temurin:21-jre AS generated

COPY --from=wirespec /cli.jar /cli.jar
WORKDIR /example
COPY . .
RUN WIRESPEC_CLI="java -jar /cli.jar" bash gen.sh

FROM rust:1-trixie AS build

# Cargo.toml refers to the crate by its path in the repository
COPY --from=wirespec /rust-serde /wirespec/src/integration/rust-serde/crate
WORKDIR /wirespec/examples/rust-petstore
COPY --from=generated /example .
RUN --mount=type=cache,target=/usr/local/cargo/registry \
    --mount=type=cache,target=target \
    cargo build --locked && cargo test --locked && cp target/debug/server /server

# Debian with OpenSSL, which reqwest links to
FROM buildpack-deps:trixie-curl

COPY --from=build /server /server

EXPOSE 8080
CMD ["/server"]
