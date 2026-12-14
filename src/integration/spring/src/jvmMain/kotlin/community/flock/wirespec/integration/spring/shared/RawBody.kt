package community.flock.wirespec.integration.spring.shared

/** The serialized body of a Wirespec response, and the content type of the serialization that wrote it. */
public class RawBody(
    public val bytes: ByteArray,
    public val contentType: String,
)
