package community.flock.wirespec.kotlin.serde

import community.flock.wirespec.kotlin.Wirespec
import kotlin.reflect.KType
import kotlin.test.Test
import kotlin.test.assertEquals

class ContentTypeSerializationResolverTest {

    private val json = ContentSerialization("application/json", NamedSerialization("json"))
    private val xml = ContentSerialization("application/xml", NamedSerialization("xml"))
    private val text = ContentSerialization("text/plain", NamedSerialization("text"))

    private val resolver = ContentTypeSerializationResolver(json, xml, text)

    @Test
    fun `a client writes its requests with the first serialization`() {
        assertEquals(json, resolver.writeRequest())
    }

    @Test
    fun `a request is read by its content type`() {
        assertEquals(xml, resolver.readRequest(request("Content-Type" to "application/xml")))
    }

    @Test
    fun `the content type is read without its parameters and its case`() {
        assertEquals(text, resolver.readRequest(request("content-type" to "Text/Plain; charset=utf-8")))
    }

    @Test
    fun `a request without a content type or with an unknown one is read with the first serialization`() {
        assertEquals(json, resolver.readRequest(request()))
        assertEquals(json, resolver.readRequest(request("Content-Type" to "application/octet-stream")))
    }

    @Test
    fun `a response is read by its content type`() {
        assertEquals(xml, resolver.readResponse(Wirespec.RawResponse(200, mapOf("Content-Type" to listOf("application/xml")), null)))
        assertEquals(json, resolver.readResponse(Wirespec.RawResponse(200, emptyMap(), null)))
    }

    @Test
    fun `a response is written in the type the request accepts`() {
        assertEquals(xml, resolver.writeResponse(request("Accept" to "application/xml")))
        assertEquals(text, resolver.writeResponse(request("accept" to "text/*")))
    }

    @Test
    fun `a response without an acceptable type or without accept is written with the first serialization`() {
        assertEquals(json, resolver.writeResponse(request()))
        assertEquals(json, resolver.writeResponse(request("Accept" to "*/*")))
        assertEquals(json, resolver.writeResponse(request("Accept" to "image/png")))
    }

    @Test
    fun `the quality of a media range decides, and then the order of the header`() {
        assertEquals(text, resolver.writeResponse(request("Accept" to "application/xml;q=0.5, text/plain")))
        assertEquals(xml, resolver.writeResponse(request("Accept" to "application/xml, text/plain")))
        assertEquals(text, resolver.writeResponse(request("Accept" to "application/xml;q=0.5", "Accept" to "text/plain;q=0.9")))
    }

    @Test
    fun `the most specific media range sets the quality, so a type can be refused`() {
        assertEquals(xml, resolver.writeResponse(request("Accept" to "application/json;q=0, */*")))
        assertEquals(json, resolver.writeResponse(request("Accept" to "application/*;q=0.1, application/json;q=0.2")))
    }

    private fun request(vararg headers: Pair<String, String>) = Wirespec.RawRequest(
        method = "GET",
        path = emptyList(),
        queries = emptyMap(),
        headers = headers.groupBy({ it.first }, { it.second }),
        body = null,
    )

    private data class NamedSerialization(val name: String) : Wirespec.Serialization {
        override fun <T : Any> serializeBody(t: T, type: KType): ByteArray = error(name)
        override fun <T : Any> deserializeBody(raw: ByteArray, type: KType): T = error(name)
        override fun <T : Any> serializePath(t: T, type: KType): String = error(name)
        override fun <T : Any> deserializePath(raw: String, type: KType): T = error(name)
        override fun <T : Any> serializeParam(value: T, type: KType): List<String> = error(name)
        override fun <T : Any> deserializeParam(values: List<String>, type: KType): T = error(name)
    }
}
