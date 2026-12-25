import com.acme.petstore.McpTools
import community.flock.wirespec.kotlin.Wirespec
import io.modelcontextprotocol.common.McpTransportContext
import io.modelcontextprotocol.json.McpJsonDefaults
import io.modelcontextprotocol.server.McpStatelessServerHandler
import io.modelcontextprotocol.spec.McpSchema
import io.modelcontextprotocol.spec.McpStatelessServerTransport
import reactor.core.publisher.Mono
import java.io.File

/** Sends every request of a file to the generated server, and writes a line with the result of each. */
fun main(args: Array<String>) {
    val json = McpJsonDefaults.getMapper()
    val transport = InMemoryTransport()
    McpTools(transportation) { context -> mapOf("Authorization" to listOf(context.get("authorization").toString())) }.server(transport)
    File(args[0]).forEachLine { line ->
        val message = json.readValue(line, McpSchema.JSONRPCRequest::class.java)
        val response = transport.handler.handleRequest(McpTransportContext.create(mapOf("authorization" to "Bearer token")), message).block()!!
        println("result: " + json.writeValueAsString(response.result()))
    }
}

private val transportation = object : Wirespec.Transportation {
    override suspend fun transport(request: Wirespec.RawRequest): Wirespec.RawResponse = when (request.path.last()) {
        "broken" -> error("db.internal is down")
        "forbidden" -> response(403, "text/plain", "No access".toByteArray())
        "empty" -> Wirespec.RawResponse(204, emptyMap(), null)
        "photo.png" -> response(200, "image/png", byteArrayOf(-1, 0, 1))
        "photo.pdf" -> response(200, "application/pdf", byteArrayOf(-1, 0, 1, 2))
        else -> response(200, "text/plain;charset=UTF-8", echo(request).toByteArray())
    }
}

private fun response(status: Int, contentType: String, body: ByteArray) =
    Wirespec.RawResponse(status, mapOf("content-type" to listOf(contentType), "X-Total" to listOf("7")), body)

private fun echo(request: Wirespec.RawRequest): String = (
    listOf(request.method + " " + request.path.joinToString("|")) +
        request.queries.toSortedMap().map { (name, values) -> "?" + name + "=" + values.joinToString("|") } +
        request.headers.toSortedMap().map { (name, values) -> name + ": " + values.joinToString("|") } +
        (request.body?.decodeToString() ?: "no body")
    ).joinToString("\n")

private class InMemoryTransport : McpStatelessServerTransport {
    lateinit var handler: McpStatelessServerHandler

    override fun setMcpHandler(mcpHandler: McpStatelessServerHandler) {
        handler = mcpHandler
    }

    override fun closeGracefully(): Mono<Void> = Mono.empty()
}
