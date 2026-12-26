package community.flock.wirespec.integration.mcp.extension

import community.flock.wirespec.compiler.core.emit.PackageName
import community.flock.wirespec.compiler.core.ir.IR
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.ir.Package
import community.flock.wirespec.compiler.core.ir.RawElement
import community.flock.wirespec.compiler.core.ir.File as LanguageFile

/**
 * Scala uses the official Java SDK, `io.modelcontextprotocol.sdk:mcp`, as there is no official Scala SDK. The
 * transportation is synchronous, so a call runs on a thread that may block.
 */
internal object ScalaMcp : McpDialect {

    override fun extend(ir: IR, packageName: PackageName, server: McpServer, tools: List<McpTool>): IR = ir + listOf(
        LanguageFile(Name.of(packageName.toDir() + MCP_DEFINITION), listOf(Package(packageName.value), mcpDefinition(server, tools))),
        LanguageFile(Name.of(packageName.toDir() + MCP_TOOLS), listOf(RawElement("package ${packageName.value}\n\n$SOURCE\n"))),
        scalaHandlers(packageName, tools),
    )

    private val SOURCE = """
        |import community.flock.wirespec.scala.Wirespec
        |import io.modelcontextprotocol.common.McpTransportContext
        |import io.modelcontextprotocol.json.McpJsonDefaults
        |import io.modelcontextprotocol.server.{McpServer, McpStatelessAsyncServer}
        |import io.modelcontextprotocol.server.McpStatelessServerFeatures.AsyncToolSpecification
        |import io.modelcontextprotocol.spec.{McpSchema, McpStatelessServerTransport}
        |import java.nio.charset.StandardCharsets.UTF_8
        |import java.util.{Base64, UUID}
        |import reactor.core.publisher.Mono
        |import reactor.core.scheduler.Schedulers
        |import scala.jdk.CollectionConverters._
        |import scala.util.control.NonFatal
        |
        |/**
        | * The endpoints of the contract as tools for the MCP Java SDK.
        | *
        | * A tool calls its endpoint through the transportation, with the headers taken from the context of the MCP request,
        | * such as the credentials of the caller. When the transportation fails, the client is only told that the call failed:
        | * log the cause in the transportation.
        | */
        |class McpTools(transportation: Wirespec.Transportation, headers: McpTransportContext => Map[String, List[String]]) {
        |  private val json = McpJsonDefaults.getMapper()
        |
        |  /** A server with only these tools, that answers what the transport receives. */
        |  def server(transport: McpStatelessServerTransport): McpStatelessAsyncServer = {
        |    val server = McpDefinition.server()
        |    McpServer.async(transport)
        |      .serverInfo(server.name, server.version)
        |      .instructions(server.instructions.orNull)
        |      .capabilities(McpSchema.ServerCapabilities.builder().tools(false).build())
        |      .tools(tools().asJava)
        |      .build()
        |  }
        |
        |  /** The tools, to add to a server of your own. */
        |  def tools(): List[AsyncToolSpecification] = McpDefinition.tools().map { tool =>
        |    new AsyncToolSpecification(
        |      json.readValue(tool.definition, classOf[McpSchema.Tool]),
        |      (context, request) => {
        |        val callerHeaders = headers(context)
        |        val arguments = Option(request.arguments()).map(_.asScala.toMap).getOrElse(Map.empty[String, Object])
        |        Mono.fromCallable(() => call(tool, arguments, callerHeaders)).subscribeOn(Schedulers.boundedElastic())
        |      }
        |    )
        |  }
        |
        |  private def call(tool: McpDefinition.Tool, arguments: Map[String, Object], headers: Map[String, List[String]]): McpSchema.CallToolResult =
        |    try result(tool, transportation.transport(request(tool, arguments, headers)))
        |    catch {
        |      case e: McpTools.InvalidArgument => result(isError = true, List(text(e.getMessage)))
        |      case NonFatal(_) => result(isError = true, List(text("The call failed, it may or may not have been carried out")))
        |    }
        |
        |  private def request(tool: McpDefinition.Tool, givenArguments: Map[String, Object], callerHeaders: Map[String, List[String]]): Wirespec.RawRequest = {
        |    val arguments = givenArguments.filter { case (_, value) => value != null }
        |    val missing = tool.required.filterNot(arguments.contains)
        |    if (missing.nonEmpty) invalid("Missing arguments: " + missing.mkString(", "))
        |    val unknown = arguments.keys.filterNot(tool.arguments.contains)
        |    if (unknown.nonEmpty) invalid("Unknown arguments: " + unknown.mkString(", "))
        |    val boundary = "wirespec-" + UUID.randomUUID()
        |    val isForm = tool.contentType.contains("multipart/form-data")
        |    val body = arguments.get("body").map { body =>
        |      if (isForm) form(tool, body, boundary) else (if (tool.isText) string(body) else json.writeValueAsString(body)).getBytes(UTF_8)
        |    }
        |    val contentType = tool.contentType.filter(_ => body.isDefined).map(it => "Content-Type" -> List(it + (if (isForm) "; boundary=" + boundary else "")))
        |    // The name of a header is not case-sensitive, so a header of the caller replaces an argument
        |    val headers = (values(tool.headers, arguments) ++ contentType).filterNot { case (name, _) => callerHeaders.keys.exists(_.equalsIgnoreCase(name)) } ++ callerHeaders
        |    Wirespec.RawRequest(
        |      method = tool.method,
        |      path = tool.path.map(it => if (it.startsWith("{")) segment(it.substring(1, it.length - 1), arguments) else it),
        |      queries = values(tool.queries, arguments),
        |      headers = headers,
        |      body = body
        |    )
        |  }
        |
        |  /** A blank value, or one that means another folder, would make the path that of another endpoint. */
        |  private def segment(name: String, arguments: Map[String, Object]): String = {
        |    val value = string(arguments(name))
        |    if (value.isBlank || value == "." || value == "..") invalid(name + " cannot be \"" + value + "\"")
        |    value
        |  }
        |
        |  private def values(names: List[String], arguments: Map[String, Object]): Map[String, List[String]] =
        |    names.flatMap(name => arguments.get(name).map(value => name -> list(value).map(string))).toMap
        |
        |  private def list(value: Object): List[Object] = value match {
        |    case list: java.util.List[_] => list.asScala.toList.map(_.asInstanceOf[Object]).filter(_ != null)
        |    case _ => List(value)
        |  }
        |
        |  private def string(value: Object): String = value match {
        |    case string: String => string
        |    case _ => json.writeValueAsString(value)
        |  }
        |
        |  private def form(tool: McpDefinition.Tool, body: Object, boundary: String): Array[Byte] = {
        |    val parts = fields(body).getOrElse(invalid("body is no object")).flatMap {
        |      case (_, null) => Nil
        |      case (name, value) if tool.files.contains(name) => list(value).map(file(name, _))
        |      case (name, value) => List(("Content-Disposition: form-data; name=\"" + quoted(name) + "\"\r\n\r\n", string(value).getBytes(UTF_8)))
        |    }
        |    parts.flatMap { case (head, content) => ("--" + boundary + "\r\n" + head).getBytes(UTF_8) ++ content ++ "\r\n".getBytes(UTF_8) }.toArray ++ ("--" + boundary + "--\r\n").getBytes(UTF_8)
        |  }
        |
        |  private def fields(value: Object): Option[List[(String, Object)]] = value match {
        |    case map: java.util.Map[_, _] => Some(map.asScala.toList.map { case (name, value) => name.toString -> value.asInstanceOf[Object] })
        |    case _ => None
        |  }
        |
        |  private def file(field: String, file: Object): (String, Array[Byte]) = {
        |    val values = fields(file).getOrElse(Nil).toMap
        |    (values.get("name"), values.get("contentBase64")) match {
        |      case (Some(name: String), Some(content: String)) =>
        |        val head = "Content-Disposition: form-data; name=\"" + quoted(field) + "\"; filename=\"" + quoted(name) + "\"\r\nContent-Type: application/octet-stream\r\n\r\n"
        |        try (head, Base64.getDecoder.decode(content.filterNot(_.isWhitespace)))
        |        catch { case _: IllegalArgumentException => invalid(field + ".contentBase64 is not valid base64") }
        |      case _ => invalid(field + " needs a name and contentBase64")
        |    }
        |  }
        |
        |  /** As a browser writes a name between quotes. */
        |  private def quoted(value: String): String = value.replace("\"", "%22").replace("\r", "%0D").replace("\n", "%0A")
        |
        |  private def result(tool: McpDefinition.Tool, response: Wirespec.RawResponse): McpSchema.CallToolResult = {
        |    val body = response.body.filter(_.nonEmpty)
        |    val status = "HTTP " + response.statusCode
        |    if (response.statusCode < 200 || response.statusCode > 299) result(isError = true, List(text((status + " " + body.map(new String(_, UTF_8)).getOrElse("")).trim)))
        |    else {
        |      val content = body.map(this.content(tool, _, header(response, "Content-Type").map(_.head).getOrElse("application/json"))).getOrElse(text("Done (" + status + ")"))
        |      result(isError = false, content :: tool.responseHeaders.flatMap(name => header(response, name).map(values => text(name + ": " + values.mkString(", ")))))
        |    }
        |  }
        |
        |  private def content(tool: McpDefinition.Tool, body: Array[Byte], contentType: String): McpSchema.Content = {
        |    val contentTypeName = contentType.takeWhile(_ != ';').trim.toLowerCase
        |    lazy val base64 = Base64.getEncoder.encodeToString(body)
        |    contentTypeName match {
        |      case it if it.startsWith("text/") || it == "application/json" || it == "application/xml" || it.endsWith("+json") => text(new String(body, UTF_8))
        |      case "image/png" | "image/jpeg" | "image/gif" | "image/webp" => McpSchema.ImageContent.builder(base64, contentTypeName).build()
        |      case _ => McpSchema.EmbeddedResource.builder(McpSchema.BlobResourceContents.builder("tool://" + tool.name, base64).mimeType(contentTypeName).build()).build()
        |    }
        |  }
        |
        |  private def header(response: Wirespec.RawResponse, name: String): Option[List[String]] =
        |    response.headers.collectFirst { case (key, values) if key.equalsIgnoreCase(name) && values.nonEmpty => values }
        |
        |  private def text(text: String): McpSchema.Content = McpSchema.TextContent.builder(text).build()
        |
        |  private def result(isError: Boolean, content: List[McpSchema.Content]): McpSchema.CallToolResult = McpSchema.CallToolResult.builder(content.asJava).isError(isError).build()
        |
        |  private def invalid(message: String): Nothing = throw new McpTools.InvalidArgument(message)
        |}
        |
        |private object McpTools {
        |  /** The model gets to see the message, so it can correct the call. */
        |  class InvalidArgument(message: String) extends RuntimeException(message)
        |}
    """.trimMargin()
}
