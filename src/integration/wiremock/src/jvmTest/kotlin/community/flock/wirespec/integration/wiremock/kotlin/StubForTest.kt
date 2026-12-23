package community.flock.wirespec.integration.wiremock.kotlin

import com.fasterxml.jackson.databind.ObjectMapper
import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig
import community.flock.wirespec.integration.jackson.v2.kotlin.WirespecSerialization
import community.flock.wirespec.integration.wiremock.kotlin.generated.endpoint.GetTodoById
import community.flock.wirespec.integration.wiremock.kotlin.generated.endpoint.GetTodoProblem
import community.flock.wirespec.integration.wiremock.kotlin.generated.endpoint.GetTodos
import community.flock.wirespec.integration.wiremock.kotlin.generated.model.Error
import community.flock.wirespec.integration.wiremock.kotlin.generated.model.TodoDto
import community.flock.wirespec.kotlin.Wirespec
import community.flock.wirespec.kotlin.serde.ContentSerialization
import community.flock.wirespec.kotlin.serde.ContentTypeSerializationResolver
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.reflect.KType
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StubForTest {

    private lateinit var server: WireMockServer
    private val client = HttpClient.newHttpClient()

    @BeforeEach
    fun startServer() {
        server = WireMockServer(wireMockConfig().dynamicPort())
        server.start()
    }

    @AfterEach
    fun stopServer() {
        server.stop()
    }

    @Test
    fun `stubs a static-path endpoint`() {
        val todos = listOf(TodoDto(id = "1", name = "Buy milk", done = false))

        server.stubFor(wirespec(GetTodos.api).willReturn(GetTodos.Response200(todos)))

        val response = get("/api/todos")

        assertEquals(200, response.statusCode())
        assertEquals("""[{"id":"1","name":"Buy milk","done":false}]""", response.body())
    }

    @Test
    fun `stubs a templated-path endpoint with a custom serialization`() {
        val todo = TodoDto(id = "abc", name = "Walk dog", done = true)
        val customSerialization = WirespecSerialization(ObjectMapper())

        server.stubFor(wirespec(GetTodoById.api).willReturn(GetTodoById.Response200(todo), customSerialization))

        val response = get("/api/todos/abc")

        assertEquals(200, response.statusCode())
        assertEquals("""{"id":"abc","name":"Walk dog","done":true}""", response.body())
    }

    @Test
    fun `stubs a non-2xx typed response with the correct status code`() {
        val err = Error(code = 404, description = "not found")

        server.stubFor(wirespec(GetTodoById.api).willReturn(GetTodoById.Response404(err)))

        val response = get("/api/todos/anything")

        assertEquals(404, response.statusCode())
        assertTrue(response.body().contains("not found"))
    }

    @Test
    fun `urlPatternFor turns wirespec path params into non-slash matchers`() {
        val pattern = urlPatternFor("/api/todos/{id}")
        assertTrue(pattern.match("/api/todos/abc").isExactMatch)
        assertTrue(pattern.match("/api/todos/123-xyz").isExactMatch)
        assertTrue(!pattern.match("/api/todos/abc/extra").isExactMatch)
        assertTrue(!pattern.match("/api/users/abc").isExactMatch)
    }

    @Test
    fun `stubs a response per content type, chosen by the accept header of the request`() {
        val json = WirespecSerialization(ObjectMapper())
        val resolver = ContentTypeSerializationResolver(
            ContentSerialization("application/json", json),
            ContentSerialization("application/vnd.reversed", ReversedSerialization(json)),
        )
        val todo = TodoDto(id = "abc", name = "Walk dog", done = true)
        val body = """{"id":"abc","name":"Walk dog","done":true}"""

        wirespec(GetTodoById.api).willReturnPerContentType(GetTodoById.Response200(todo), resolver).forEach(server::stubFor)

        val reversed = get("/api/todos/abc", "Accept" to "application/vnd.reversed")
        assertEquals(body.reversed(), reversed.body())
        assertEquals("application/vnd.reversed", reversed.headers().firstValue("Content-Type").orElse(null))

        val default = get("/api/todos/abc")
        assertEquals(body, default.body())
        assertEquals("application/json", default.headers().firstValue("Content-Type").orElse(null))
    }

    @Test
    fun `keeps the content type a response declares, and only that one`() {
        val resolver = ContentTypeSerializationResolver(ContentSerialization("application/json", WirespecSerialization(ObjectMapper())))
        val todo = TodoDto(id = "abc", name = "Walk dog", done = true)

        fun contentTypesOf(declared: String?): List<String> {
            server.resetAll()
            wirespec(GetTodoProblem.api).willReturnPerContentType(GetTodoProblem.Response200(declared, todo), resolver).forEach(server::stubFor)
            return get("/api/problems/abc").headers().allValues("Content-Type")
        }

        assertEquals(listOf("application/problem+json"), contentTypesOf("application/problem+json"))
        assertEquals(listOf("application/json"), contentTypesOf(null))
    }

    private fun get(path: String, vararg headers: Pair<String, String>): HttpResponse<String> {
        val request = HttpRequest.newBuilder().uri(URI.create("${server.baseUrl()}$path"))
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .GET()
            .build()
        return client.send(request, HttpResponse.BodyHandlers.ofString())
    }

    /** JSON written backwards: a content type that is not JSON. */
    private class ReversedSerialization(private val json: Wirespec.Serialization) : Wirespec.Serialization by json {
        override fun <T : Any> serializeBody(t: T, type: KType): ByteArray = json.serializeBody(t, type).reversedArray()
        override fun <T : Any> deserializeBody(raw: ByteArray, type: KType): T = json.deserializeBody(raw.reversedArray(), type)
    }
}
