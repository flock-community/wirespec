import com.acme.petstore.McpTools
import community.flock.wirespec.scala.Wirespec
import io.modelcontextprotocol.common.McpTransportContext
import io.modelcontextprotocol.json.McpJsonDefaults
import io.modelcontextprotocol.server.McpStatelessServerHandler
import io.modelcontextprotocol.spec.{McpSchema, McpStatelessServerTransport}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import reactor.core.publisher.Mono
import scala.jdk.CollectionConverters._

/** Sends every request of a file to the generated server, and writes a line with the result of each. */
object Conversation {

  private val json = McpJsonDefaults.getMapper()

  def main(args: Array[String]): Unit = {
    val transport = new InMemoryTransport
    new McpTools(transportation, context => Map("Authorization" -> List(String.valueOf(context.get("authorization"))))).server(transport)
    val context = McpTransportContext.create(java.util.Map.of("authorization", "Bearer token"))
    Files.readAllLines(Path.of(args(0))).asScala.foreach { line =>
      val message = json.readValue(line, classOf[McpSchema.JSONRPCRequest])
      println("result: " + json.writeValueAsString(transport.handler.handleRequest(context, message).block().result()))
    }
  }

  private val transportation: Wirespec.Transportation = new Wirespec.Transportation {
    override def transport(request: Wirespec.RawRequest): Wirespec.RawResponse = request.path.last match {
      case "broken" => throw new IllegalStateException("db.internal is down")
      case "forbidden" => response(403, "text/plain", "No access".getBytes(UTF_8))
      case "empty" => Wirespec.RawResponse(204, Map.empty, None)
      case "photo.png" => response(200, "image/png", Array[Byte](-1, 0, 1))
      case "photo.pdf" => response(200, "application/pdf", Array[Byte](-1, 0, 1, 2))
      case _ => response(200, "text/plain;charset=UTF-8", echo(request).getBytes(UTF_8))
    }
  }

  private def response(status: Int, contentType: String, body: Array[Byte]): Wirespec.RawResponse =
    Wirespec.RawResponse(status, Map("content-type" -> List(contentType), "X-Total" -> List("7")), Some(body))

  private def echo(request: Wirespec.RawRequest): String = (
    List(request.method + " " + request.path.mkString("|"))
      ++ request.queries.toList.sortBy(_._1).map { case (name, values) => "?" + name + "=" + values.mkString("|") }
      ++ request.headers.toList.sortBy(_._1).map { case (name, values) => name + ": " + values.mkString("|") }
      ++ List(request.body.map(new String(_, UTF_8)).getOrElse("no body"))
  ).mkString("\n")

  private class InMemoryTransport extends McpStatelessServerTransport {
    var handler: McpStatelessServerHandler = null

    override def setMcpHandler(handler: McpStatelessServerHandler): Unit = this.handler = handler

    override def closeGracefully(): Mono[Void] = Mono.empty()
  }
}
