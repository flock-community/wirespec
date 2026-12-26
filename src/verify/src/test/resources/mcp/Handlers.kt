import com.acme.notes.McpHandlers
import com.acme.notes.McpTools
import com.acme.notes.endpoint.GetArchive
import com.acme.notes.endpoint.GetLatestNote
import com.acme.notes.endpoint.GetNote
import com.acme.notes.endpoint.GetPicture
import com.acme.notes.endpoint.PutNote
import community.flock.wirespec.kotlin.Wirespec
import io.modelcontextprotocol.common.McpTransportContext
import io.modelcontextprotocol.json.McpJsonDefaults
import io.modelcontextprotocol.server.McpStatelessServerHandler
import io.modelcontextprotocol.spec.McpSchema
import io.modelcontextprotocol.spec.McpStatelessServerTransport
import reactor.core.publisher.Mono
import java.io.File
import kotlin.reflect.KType

/** Sends every request of a file to the generated server, whose tools call the handlers below. */
fun main(args: Array<String>) {
    val json = McpJsonDefaults.getMapper()
    val transport = InMemoryTransport()
    McpTools(McpHandlers(listOf(NoteController(), FileController()), TextSerialization)) { emptyMap() }.server(transport)
    File(args[0]).forEachLine { line ->
        val message = json.readValue(line, McpSchema.JSONRPCRequest::class.java)
        println("result: " + json.writeValueAsString(transport.handler.handleRequest(McpTransportContext.EMPTY, message).block()!!.result()))
    }
}

private class NoteController : GetNote.Handler, GetLatestNote.Handler, PutNote.Handler {
    override suspend fun getNote(request: GetNote.Request): GetNote.Response<*> = when (request.path.id) {
        "broken" -> error("db.internal is down")
        "none" -> GetNote.Response404("No such note")
        else -> GetNote.Response200(xTotal = 3, body = "Note " + request.path.id + ", lines " + request.queries.lines)
    }

    override suspend fun getLatestNote(request: GetLatestNote.Request): GetLatestNote.Response<*> = GetLatestNote.Response200("The latest note")

    override suspend fun putNote(request: PutNote.Request): PutNote.Response<*> {
        check(request.body == "Milk & \"eggs\"" && request.headers.Editor == "Ann") { request.toString() }
        return PutNote.Response204
    }
}

private class FileController : GetPicture.Handler, GetArchive.Handler {
    override suspend fun getPicture(request: GetPicture.Request): GetPicture.Response<*> = GetPicture.Response200(contentType = "image/png", body = byteArrayOf(-1, 0, 1))

    override suspend fun getArchive(request: GetArchive.Request): GetArchive.Response<*> = GetArchive.Response200(byteArrayOf(-1, 0, 1, 2))
}

@Suppress("UNCHECKED_CAST")
private object TextSerialization : Wirespec.Serialization {
    override fun <T : Any> serializeBody(t: T, type: KType): ByteArray = t.toString().toByteArray()
    override fun <T : Any> deserializeBody(raw: ByteArray, type: KType): T = raw.decodeToString() as T
    override fun <T : Any> serializePath(t: T, type: KType): String = t.toString()
    override fun <T : Any> deserializePath(raw: String, type: KType): T = raw as T
    override fun <T : Any> serializeParam(value: T, type: KType): List<String> = listOf(value.toString())
    override fun <T : Any> deserializeParam(values: List<String>, type: KType): T = (if (type.classifier == Int::class) values.first().toInt() else values.first()) as T
}

private class InMemoryTransport : McpStatelessServerTransport {
    lateinit var handler: McpStatelessServerHandler

    override fun setMcpHandler(mcpHandler: McpStatelessServerHandler) {
        handler = mcpHandler
    }

    override fun closeGracefully(): Mono<Void> = Mono.empty()
}
