package community.flock.wirespec.kotlin.serde

import community.flock.wirespec.kotlin.Wirespec

/** A serialization and the content type it reads and writes, such as `application/json`. */
public data class ContentSerialization(
    val contentType: String,
    val serialization: Wirespec.Serialization,
)

/**
 * Chooses the serialization of a message from the raw message, so one API can serve several content types. The
 * generated code takes the serialization it is given: an integration asks the resolver which one to give it.
 */
public interface SerializationResolver {
    /** The serialization a client writes its requests with: no raw request exists before they are written. */
    public fun writeRequest(): ContentSerialization

    /** The serialization a server reads [request] with, such as by its `Content-Type`. */
    public fun readRequest(request: Wirespec.RawRequest): ContentSerialization

    /** The serialization a server writes its response to [request] with, such as by its `Accept`. */
    public fun writeResponse(request: Wirespec.RawRequest): ContentSerialization

    /** The serialization a client reads [response] with, such as by its `Content-Type`. */
    public fun readResponse(response: Wirespec.RawResponse): ContentSerialization
}

/**
 * Resolves by the `Content-Type` and `Accept` headers, among [serializations]. The first is the default: a client writes
 * with it, and it reads and writes every message whose headers name no content type of the others.
 */
public class ContentTypeSerializationResolver(
    default: ContentSerialization,
    vararg others: ContentSerialization,
) : SerializationResolver {

    public val serializations: List<ContentSerialization> = listOf(default) + others

    override fun writeRequest(): ContentSerialization = serializations.first()

    override fun readRequest(request: Wirespec.RawRequest): ContentSerialization = request.headers.contentSerialization()

    override fun writeResponse(request: Wirespec.RawRequest): ContentSerialization = request.headers.values(ACCEPT)
        .flatMap { it.split(",") }
        .filter { it.isNotBlank() }
        .mapIndexed { position, range -> range.toMediaRange(position) }
        .let { ranges -> serializations.mapNotNull { serialization -> ranges.rangeOf(serialization)?.let { serialization to it } } }
        .filter { (_, range) -> range.quality > 0 }
        .minWithOrNull(compareByDescending<Pair<ContentSerialization, MediaRange>> { (_, range) -> range.quality }.thenBy { (_, range) -> range.position })
        ?.first
        ?: writeRequest()

    override fun readResponse(response: Wirespec.RawResponse): ContentSerialization = response.headers.contentSerialization()

    private fun Map<String, List<String>>.contentSerialization(): ContentSerialization = values(CONTENT_TYPE).firstOrNull()
        ?.mediaType()
        ?.let { type -> serializations.find { it.contentType.mediaType() == type } }
        ?: writeRequest()

    private companion object {
        const val CONTENT_TYPE = "Content-Type"
        const val ACCEPT = "Accept"
    }
}

/** A media range of an `Accept` header, such as `text/html;q=0.8`, and where the header lists it. */
private data class MediaRange(val type: String, val quality: Double, val position: Int) {
    val specificity: Int = when {
        type == "*/*" -> 0
        type.endsWith("/*") -> 1
        else -> 2
    }

    fun matches(mediaType: String): Boolean = type == "*/*" || type == mediaType || (type.endsWith("/*") && mediaType.startsWith(type.removeSuffix("*")))
}

/**
 * The range that sets the quality of [serialization]: the most specific one that matches it, so `application/xml;q=0`
 * refuses XML even when the header also accepts every type (RFC 9110, section 12.5.1).
 */
private fun List<MediaRange>.rangeOf(serialization: ContentSerialization): MediaRange? = serialization.contentType.mediaType()
    .let { mediaType -> filter { it.matches(mediaType) }.maxByOrNull { it.specificity } }

private fun String.toMediaRange(position: Int): MediaRange = split(";").map { it.trim() }.let { parts ->
    MediaRange(
        type = parts.first().lowercase(),
        quality = parts.drop(1).find { it.startsWith("q=") }?.substringAfter("=")?.toDoubleOrNull() ?: 1.0,
        position = position,
    )
}

/** The media type without its parameters, such as `application/json` for `application/json; charset=utf-8`. */
private fun String.mediaType(): String = substringBefore(";").trim().lowercase()

/** Header names are case-insensitive (RFC 9110). */
private fun Map<String, List<String>>.values(name: String): List<String> = filterKeys { it.equals(name, ignoreCase = true) }.values.flatten()
