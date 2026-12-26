package community.flock.wirespec.integration.mcp

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import community.flock.wirespec.integration.jackson.v2.kotlin.WirespecModuleKotlin
import community.flock.wirespec.integration.jackson.v2.kotlin.WirespecSerialization
import community.flock.wirespec.integration.mcp.kotlin.generated.McpTools
import community.flock.wirespec.integration.mcp.kotlin.generated.endpoint.CreatePet
import community.flock.wirespec.integration.mcp.kotlin.generated.model.Kind
import community.flock.wirespec.kotlin.Wirespec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.modelcontextprotocol.common.McpTransportContext
import io.modelcontextprotocol.json.McpJsonDefaults
import io.modelcontextprotocol.server.McpStatelessServerHandler
import io.modelcontextprotocol.spec.McpSchema
import io.modelcontextprotocol.spec.McpStatelessServerTransport
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import reactor.core.publisher.Mono
import java.util.Base64
import kotlin.test.Test

/** Runs the generated tools in the server of the MCP Java SDK. */
class McpToolsTest {

    private val objectMapper = ObjectMapper().registerKotlinModule().registerModule(WirespecModuleKotlin())
    private val calls = mutableListOf<Wirespec.RawRequest>()

    @Test
    fun introducesTheServerOfTheContract() {
        val result = server().rpc("initialize", """{"protocolVersion":"2025-11-25","capabilities":{},"clientInfo":{"name":"test","version":"1"}}""")

        result["serverInfo"] shouldBe json("""{"name":"petstore","version":"2.1.0"}""")
        result["instructions"].asText() shouldBe "Pets and their photos.\n\n- A pet is identified by its id."
    }

    @Test
    fun listsAToolForEveryEndpointThatIsNotIgnored() {
        val tools = server().rpc("tools/list")["tools"]

        tools.map { it["name"].asText() } shouldContainExactly listOf("list_pets", "GetPetById", "CreatePet", "PutNotes", "AddPhotos", "GetPhoto")
        tools[0] shouldBe json(
            """
            {
              "name": "list_pets",
              "title": "List pets",
              "description": "The pets in the store, by name. Calls GET /api/pets. Returns Pet[].",
              "inputSchema": {
                "type": "object",
                "properties": {
                  "tags": { "type": "array", "items": { "type": "string" }, "description": "Only the pets with one of these tags" },
                  "page": { "type": "integer", "minimum": 0 },
                  "X-Request-Id": { "type": "string" }
                },
                "required": [],
                "additionalProperties": false
              },
              "annotations": { "title": "List pets", "readOnlyHint": true, "destructiveHint": false, "idempotentHint": true, "openWorldHint": false }
            }
            """,
        )
        tools[3]["description"].asText() shouldBe "Changes the notes of a pet. Calls PUT /api/pets/{id}/notes."
        tools[3]["annotations"]["destructiveHint"].asBoolean() shouldBe false
    }

    @Test
    fun writesTheTypesOfABodyOut() {
        server().rpc("tools/list")["tools"][2]["inputSchema"]["properties"]["body"] shouldBe json(
            """
            {
              "type": "object",
              "description": "A pet, and its young",
              "properties": {
                "id": { "type": "string", "pattern": "^[a-z0-9/.-]{1,36}$" },
                "name": { "type": "string", "description": "What the pet answers to" },
                "kind": { "type": "string", "enum": ["CAT", "DOG"] },
                "weight": { "type": "number" },
                "owner": {
                  "anyOf": [
                    { "type": "object", "properties": { "born": { "type": "string", "format": "date" } }, "required": ["born"] },
                    { "type": "object", "properties": { "city": { "type": "string" } }, "required": ["city"] }
                  ]
                },
                "young": { "type": "array", "items": {} },
                "labels": { "type": "object", "additionalProperties": { "anyOf": [{ "type": "string" }, { "type": "null" }] } }
              },
              "required": ["name"]
            }
            """,
        )
    }

    @Test
    fun callsTheEndpointWithTheCredentialsOfTheCaller() {
        val server = server(Wirespec.RawResponse(200, mapOf("content-type" to listOf("application/json;charset=UTF-8"), "X-Total" to listOf("7")), "[]".encodeToByteArray()))

        server.call("list_pets", """{"tags":["a b","\u00e9"],"page":2,"X-Request-Id":"x"}""") shouldBe
            json("""{"content":[{"type":"text","text":"[]"},{"type":"text","text":"x-total: 7"}],"isError":false}""")
        calls.single().run {
            method shouldBe "GET"
            path shouldBe listOf("api", "pets")
            queries shouldBe mapOf("tags" to listOf("a b", "é"), "page" to listOf("2"))
            headers shouldBe mapOf("X-Request-Id" to listOf("x"), "Authorization" to listOf("Bearer token"))
            body shouldBe null
        }
    }

    @Test
    fun sendsABodyThatTheEndpointReads() {
        val server = server(Wirespec.RawResponse(204, emptyMap(), null))

        server.call("CreatePet", """{"body":{"name":"Rex \"the\" dog","kind":"CAT"}}""")
        server.call("PutNotes", """{"id":"1","body":"likes \"fish\""}""") shouldBe json("""{"content":[{"type":"text","text":"Done (HTTP 204)"}],"isError":false}""")

        CreatePet.fromRawRequest(WirespecSerialization(objectMapper), calls[0]).body.run {
            name shouldBe "Rex \"the\" dog"
            kind shouldBe Kind.CAT
        }
        // The serializations write a String body as text, not as JSON
        calls[1].body?.decodeToString() shouldBe "likes \"fish\""
    }

    @Test
    fun sendsFilesAsAForm() {
        val content = Base64.getEncoder().encodeToString("photo".encodeToByteArray())

        server(Wirespec.RawResponse(204, emptyMap(), null))
            .call("AddPhotos", """{"id":"1","body":{"caption":"In the \"sun\"","photos":[{"name":"a\"\r\n.png","contentBase64":"$content"},{"name":"b.png","contentBase64":"$content"}]}}""")

        val request = calls.single()
        val boundary = request.headers.getValue("Content-Type").single().substringAfter("boundary=")
        request.body?.decodeToString() shouldBe listOf(
            "--$boundary",
            "Content-Disposition: form-data; name=\"caption\"",
            "",
            "In the \"sun\"",
            "--$boundary",
            "Content-Disposition: form-data; name=\"photos\"; filename=\"a%22%0D%0A.png\"",
            "Content-Type: application/octet-stream",
            "",
            "photo",
            "--$boundary",
            "Content-Disposition: form-data; name=\"photos\"; filename=\"b.png\"",
            "Content-Type: application/octet-stream",
            "",
            "photo",
            "--$boundary--",
            "",
        ).joinToString("\r\n")
    }

    @Test
    fun answersWithAnImageOrAFile() {
        val content = byteArrayOf(-1, 0, 1)
        val base64 = Base64.getEncoder().encodeToString(content)
        fun photo(type: String) = server(Wirespec.RawResponse(200, mapOf("Content-Type" to listOf(type)), content)).call("GetPhoto", """{"id":"1","name":"a"}""")["content"].single()

        photo("image/png") shouldBe json("""{"type":"image","data":"$base64","mimeType":"image/png"}""")
        photo("application/pdf") shouldBe json("""{"type":"resource","resource":{"uri":"tool://GetPhoto","mimeType":"application/pdf","blob":"$base64"}}""")
    }

    @Test
    fun tellsTheModelWhatTheEndpointRefuses() {
        server(Wirespec.RawResponse(403, emptyMap(), "No access".encodeToByteArray())).call("GetPetById", """{"id":"1"}""") shouldBe refusal("HTTP 403 No access")
    }

    @Test
    fun refusesArgumentsThatDoNotFitWithoutACall() {
        val server = server()

        // The SDK checks the arguments against the schema of the tool, and the tool what a schema cannot express
        listOf("{}", """{"id":" "}""", """{"id":"1","name":"Rex"}""").forEach { server.call("GetPetById", it)["isError"].asBoolean() shouldBe true }
        listOf(".", "..").forEach { server.call("GetPetById", """{"id":"$it"}""") shouldBe refusal("id cannot be \"$it\"") }
        server.call("AddPhotos", """{"id":"1","body":{"photos":[{"name":"a","contentBase64":"?"}]}}""") shouldBe refusal("photos.contentBase64 is not valid base64")
        calls shouldBe emptyList()
    }

    @Test
    fun reportsAFailureWithoutTellingTheClientWhatWentWrong() {
        server { error("db.internal is down") }.call("GetPetById", """{"id":"1"}""") shouldBe refusal("The call failed, it may or may not have been carried out")
    }

    @Test
    fun keepsACallOnTheThreadOfTheRequest() {
        val threads = mutableListOf<Thread>()
        val transport = InMemoryTransport()
        McpTools(
            {
                coroutineScope { launch { threads.add(Thread.currentThread()) } }
                Wirespec.RawResponse(200, emptyMap(), null)
            },
        ) { emptyMap() }.server(transport)

        transport.call("GetPetById", """{"id":"1"}""")

        threads shouldBe listOf(Thread.currentThread())
    }

    private fun server(response: Wirespec.RawResponse = Wirespec.RawResponse(200, emptyMap(), null)): InMemoryTransport = server {
        calls.add(it)
        response
    }

    private fun server(transportation: (Wirespec.RawRequest) -> Wirespec.RawResponse): InMemoryTransport = InMemoryTransport().also { transport ->
        McpTools({ transportation(it) }) { context -> mapOf("Authorization" to listOf(context.get("authorization").toString())) }.server(transport)
    }

    private fun InMemoryTransport.rpc(method: String, params: String = "{}"): JsonNode = handler
        .handleRequest(McpTransportContext.create(mapOf("authorization" to "Bearer token")), McpSchema.JSONRPCRequest(method, 1, objectMapper.readValue(params, Map::class.java)))
        .block()!!
        .let { json(McpJsonDefaults.getMapper().writeValueAsString(it.result())) }

    private fun InMemoryTransport.call(tool: String, arguments: String): JsonNode = rpc("tools/call", """{"name":"$tool","arguments":$arguments}""")

    private fun refusal(text: String): JsonNode = objectMapper.valueToTree(mapOf("content" to listOf(mapOf("type" to "text", "text" to text)), "isError" to true))

    private fun json(value: String): JsonNode = objectMapper.readTree(value)

    private class InMemoryTransport : McpStatelessServerTransport {
        lateinit var handler: McpStatelessServerHandler

        override fun setMcpHandler(mcpHandler: McpStatelessServerHandler) {
            handler = mcpHandler
        }

        override fun closeGracefully(): Mono<Void> = Mono.empty()
    }
}
