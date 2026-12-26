package community.flock.wirespec.integration.mcp.extension

import community.flock.wirespec.compiler.core.emit.PackageName
import community.flock.wirespec.compiler.core.ir.IR
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.ir.Package
import community.flock.wirespec.compiler.core.ir.RawElement
import community.flock.wirespec.compiler.core.ir.File as LanguageFile

/**
 * Kotlin uses the official Java SDK, `io.modelcontextprotocol.sdk:mcp`: the server of the Kotlin SDK only runs in Ktor.
 * The transportation is a coroutine, which starts on the thread that handles the request.
 */
internal object KotlinMcp : McpDialect {

    override fun extend(ir: IR, packageName: PackageName, server: McpServer, tools: List<McpTool>): IR = ir + listOf(
        LanguageFile(Name.of(packageName.toDir() + MCP_DEFINITION), listOf(Package(packageName.value), mcpDefinition(server, tools))),
        LanguageFile(Name.of(packageName.toDir() + MCP_TOOLS), listOf(RawElement("package ${packageName.value}\n\n$SOURCE\n"))),
        kotlinHandlers(packageName, tools),
    )

    private val SOURCE = """
        |import community.flock.wirespec.kotlin.Wirespec
        |import io.modelcontextprotocol.common.McpTransportContext
        |import io.modelcontextprotocol.json.McpJsonDefaults
        |import io.modelcontextprotocol.server.McpServer
        |import io.modelcontextprotocol.server.McpStatelessAsyncServer
        |import io.modelcontextprotocol.server.McpStatelessServerFeatures.AsyncToolSpecification
        |import io.modelcontextprotocol.spec.McpSchema
        |import io.modelcontextprotocol.spec.McpStatelessServerTransport
        |import java.util.Base64
        |import java.util.UUID
        |import kotlin.coroutines.AbstractCoroutineContextElement
        |import kotlin.coroutines.Continuation
        |import kotlin.coroutines.ContinuationInterceptor
        |import kotlin.coroutines.startCoroutine
        |import reactor.core.publisher.Mono
        |
        |/**
        | * The endpoints of the contract as tools for the MCP Java SDK.
        | *
        | * A tool calls its endpoint through the [transportation], with the [headers] taken from the context of the MCP request,
        | * such as the credentials of the caller. When the [transportation] fails, the client is only told that the call failed:
        | * log the cause in the [transportation].
        | */
        |public class McpTools(
        |  private val transportation: Wirespec.Transportation,
        |  private val headers: (McpTransportContext) -> Map<String, List<String>>,
        |) {
        |  private val json = McpJsonDefaults.getMapper()
        |
        |  /** A server with only these tools, that answers what the [transport] receives. */
        |  public fun server(transport: McpStatelessServerTransport): McpStatelessAsyncServer = McpDefinition.server().let { server ->
        |    McpServer.async(transport)
        |      .serverInfo(server.name, server.version)
        |      .instructions(server.instructions)
        |      .capabilities(McpSchema.ServerCapabilities.builder().tools(false).build())
        |      .tools(tools())
        |      .build()
        |  }
        |
        |  /** The tools, to add to a server of your own. */
        |  public fun tools(): List<AsyncToolSpecification> = McpDefinition.tools().map { tool ->
        |    AsyncToolSpecification(json.readValue(tool.definition, McpSchema.Tool::class.java)) { context, request ->
        |      mono { call(tool, request.arguments().orEmpty(), headers(context)) }
        |    }
        |  }
        |
        |  private fun <T : Any> mono(block: suspend () -> T): Mono<T> = Mono.create { sink ->
        |    block.startCoroutine(Continuation(SameThread) { result -> result.fold({ sink.success(it) }, { sink.error(it) }) })
        |  }
        |
        |  /**
        |   * Keeps a call on the thread of the MCP request, which holds the login and the transaction of the caller. Without an
        |   * interceptor, a library such as Spring starts a coroutine for the call on another thread.
        |   */
        |  private object SameThread : AbstractCoroutineContextElement(ContinuationInterceptor), ContinuationInterceptor {
        |    override fun <T> interceptContinuation(continuation: Continuation<T>): Continuation<T> = continuation
        |  }
        |
        |  private suspend fun call(tool: McpDefinition.Tool, arguments: Map<String, Any?>, headers: Map<String, List<String>>): McpSchema.CallToolResult = try {
        |    result(tool, transportation.transport(request(tool, arguments, headers)))
        |  } catch (e: InvalidArgument) {
        |    result(isError = true, text(e.message.orEmpty()))
        |  } catch (_: Exception) {
        |    result(isError = true, text("The call failed, it may or may not have been carried out"))
        |  }
        |
        |  private fun request(tool: McpDefinition.Tool, given: Map<String, Any?>, callerHeaders: Map<String, List<String>>): Wirespec.RawRequest {
        |    val arguments = buildMap { given.forEach { (name, value) -> if (value != null) put(name, value) } }
        |    val missing = tool.required - arguments.keys
        |    if (missing.isNotEmpty()) throw InvalidArgument("Missing arguments: " + missing.joinToString())
        |    val unknown = arguments.keys - tool.arguments.toSet()
        |    if (unknown.isNotEmpty()) throw InvalidArgument("Unknown arguments: " + unknown.joinToString())
        |    val boundary = "wirespec-" + UUID.randomUUID()
        |    val isForm = tool.contentType == "multipart/form-data"
        |    val body = arguments["body"]?.let { if (isForm) form(tool, it, boundary) else (if (tool.isText) string(it) else json.writeValueAsString(it)).toByteArray() }
        |    // The name of a header is not case-sensitive, so a header of the caller replaces an argument
        |    val headers = java.util.TreeMap<String, List<String>>(String.CASE_INSENSITIVE_ORDER)
        |    headers.putAll(values(tool.headers, arguments))
        |    if (body != null) headers["Content-Type"] = listOf(tool.contentType + if (isForm) "; boundary=" + boundary else "")
        |    headers.putAll(callerHeaders)
        |    return Wirespec.RawRequest(
        |      method = tool.method,
        |      path = tool.path.map { if (it.startsWith("{")) segment(it.removeSurrounding("{", "}"), arguments) else it },
        |      queries = values(tool.queries, arguments),
        |      headers = headers,
        |      body = body,
        |    )
        |  }
        |
        |  /** A blank value, or one that means another folder, would make the path that of another endpoint. */
        |  private fun segment(name: String, arguments: Map<String, Any>): String = string(arguments.getValue(name)).also {
        |    if (it.isBlank() || it == "." || it == "..") throw InvalidArgument(name + " cannot be \"" + it + "\"")
        |  }
        |
        |  private fun values(names: List<String>, arguments: Map<String, Any>): Map<String, List<String>> = names.filter { it in arguments }.associateWith { name -> list(arguments.getValue(name)).map(::string) }
        |
        |  private fun list(value: Any): List<Any> = if (value is List<*>) value.filterNotNull() else listOf(value)
        |
        |  private fun string(value: Any): String = value as? String ?: json.writeValueAsString(value)
        |
        |  private fun form(tool: McpDefinition.Tool, body: Any, boundary: String): ByteArray = (body as? Map<*, *> ?: throw InvalidArgument("body is no object"))
        |    .flatMap { (key, value) ->
        |      val name = key.toString()
        |      when {
        |        value == null -> emptyList()
        |        name in tool.files -> list(value).map { file(name, it) }
        |        else -> listOf("Content-Disposition: form-data; name=\"" + quoted(name) + "\"\r\n\r\n" to string(value).toByteArray())
        |      }
        |    }
        |    .fold(ByteArray(0)) { form, (head, content) -> form + ("--" + boundary + "\r\n" + head).toByteArray() + content + "\r\n".toByteArray() }
        |    .plus(("--" + boundary + "--\r\n").toByteArray())
        |
        |  private fun file(field: String, file: Any): Pair<String, ByteArray> {
        |    val name = (file as? Map<*, *>)?.get("name") as? String
        |    val content = (file as? Map<*, *>)?.get("contentBase64") as? String
        |    if (name == null || content == null) throw InvalidArgument(field + " needs a name and contentBase64")
        |    return "Content-Disposition: form-data; name=\"" + quoted(field) + "\"; filename=\"" + quoted(name) + "\"\r\nContent-Type: application/octet-stream\r\n\r\n" to try {
        |      Base64.getDecoder().decode(content.filterNot { it.isWhitespace() })
        |    } catch (_: IllegalArgumentException) {
        |      throw InvalidArgument(field + ".contentBase64 is not valid base64")
        |    }
        |  }
        |
        |  /** As a browser writes a name between quotes. */
        |  private fun quoted(value: String): String = value.replace("\"", "%22").replace("\r", "%0D").replace("\n", "%0A")
        |
        |  private fun result(tool: McpDefinition.Tool, response: Wirespec.RawResponse): McpSchema.CallToolResult {
        |    val body = response.body?.takeIf { it.isNotEmpty() }
        |    val status = "HTTP " + response.statusCode
        |    return when (response.statusCode) {
        |      in 200..299 -> result(
        |        isError = false,
        |        body?.let { content(tool, it, header(response, "Content-Type")?.first() ?: "application/json") } ?: text("Done (" + status + ")"),
        |        *tool.responseHeaders.mapNotNull { name -> header(response, name)?.let { text(name + ": " + it.joinToString()) } }.toTypedArray(),
        |      )
        |      else -> result(isError = true, text((status + " " + body?.decodeToString().orEmpty()).trim()))
        |    }
        |  }
        |
        |  private fun content(tool: McpDefinition.Tool, body: ByteArray, contentType: String): McpSchema.Content {
        |    val type = contentType.substringBefore(';').trim().lowercase()
        |    return when {
        |      type.startsWith("text/") || type == "application/json" || type == "application/xml" || type.endsWith("+json") -> text(body.decodeToString())
        |      type in IMAGES -> McpSchema.ImageContent.builder(base64(body), type).build()
        |      else -> McpSchema.EmbeddedResource.builder(McpSchema.BlobResourceContents.builder("tool://" + tool.name, base64(body)).mimeType(type).build()).build()
        |    }
        |  }
        |
        |  private fun base64(content: ByteArray): String = Base64.getEncoder().encodeToString(content)
        |
        |  private fun header(response: Wirespec.RawResponse, name: String): List<String>? = response.headers.entries.find { it.key.equals(name, ignoreCase = true) }?.value?.takeIf { it.isNotEmpty() }
        |
        |  private fun text(text: String): McpSchema.Content = McpSchema.TextContent.builder(text).build()
        |
        |  private fun result(isError: Boolean, vararg content: McpSchema.Content): McpSchema.CallToolResult = McpSchema.CallToolResult.builder(content.toList()).isError(isError).build()
        |
        |  /** The model gets to see the message, so it can correct the call. */
        |  private class InvalidArgument(message: String) : RuntimeException(message)
        |
        |  private companion object {
        |    val IMAGES = setOf("image/png", "image/jpeg", "image/gif", "image/webp")
        |  }
        |}
    """.trimMargin()
}
