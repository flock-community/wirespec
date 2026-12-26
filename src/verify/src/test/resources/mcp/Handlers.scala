import com.acme.notes.{McpHandlers, McpTools}
import com.acme.notes.endpoint.{GetArchive, GetLatestNote, GetNote, GetPicture, PutNote}
import community.flock.wirespec.scala.Wirespec
import io.modelcontextprotocol.common.McpTransportContext
import io.modelcontextprotocol.json.McpJsonDefaults
import io.modelcontextprotocol.server.McpStatelessServerHandler
import io.modelcontextprotocol.spec.{McpSchema, McpStatelessServerTransport}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import reactor.core.publisher.Mono
import scala.concurrent.duration.Duration
import scala.concurrent.{Await, Future}
import scala.jdk.CollectionConverters._
import scala.reflect.ClassTag

/** Sends every request of a file to the generated server, whose tools call the handlers below. */
object Handlers {

  def main(args: Array[String]): Unit = {
    val json = McpJsonDefaults.getMapper()
    val transport = new InMemoryTransport
    val handlers = new McpHandlers[Future](List(new NoteController, new FileController), TextSerialization, [A] => (answer: Future[A]) => Await.result(answer, Duration.Inf))
    new McpTools(handlers, _ => Map.empty).server(transport)
    Files.readAllLines(Path.of(args(0))).asScala.foreach { line =>
      val message = json.readValue(line, classOf[McpSchema.JSONRPCRequest])
      println("result: " + json.writeValueAsString(transport.handler.handleRequest(McpTransportContext.EMPTY, message).block().result()))
    }
  }

  private class NoteController extends GetNote.Handler[Future] with GetLatestNote.Handler[Future] with PutNote.Handler[Future] {
    override def getNote(request: GetNote.Request): Future[GetNote.Response[?]] = request.path.id match {
      case "broken" => Future.failed(new IllegalStateException("db.internal is down"))
      case "none" => Future.successful(new GetNote.Response404("No such note"))
      case id => Future.successful(new GetNote.Response200(3, "Note " + id + ", lines " + request.queries.lines.orNull))
    }

    override def getLatestNote(request: GetLatestNote.Request.type): Future[GetLatestNote.Response[?]] = Future.successful(new GetLatestNote.Response200("The latest note"))

    override def putNote(request: PutNote.Request): Future[PutNote.Response[?]] = {
      if (request.body != "Milk & \"eggs\"" || request.headers.Editor != Some("Ann")) throw new IllegalStateException(request.toString)
      Future.successful(PutNote.Response204)
    }
  }

  private class FileController extends GetPicture.Handler[Future] with GetArchive.Handler[Future] {
    override def getPicture(request: GetPicture.Request): Future[GetPicture.Response[?]] = Future.successful(new GetPicture.Response200("image/png", Array[Byte](-1, 0, 1)))

    override def getArchive(request: GetArchive.Request): Future[GetArchive.Response[?]] = Future.successful(new GetArchive.Response200(Array[Byte](-1, 0, 1, 2)))
  }

  private object TextSerialization extends Wirespec.Serialization {
    override def serializeBody[T](t: T, `type`: ClassTag[?]): Array[Byte] = t.toString.getBytes(UTF_8)
    override def deserializeBody[T](raw: Array[Byte], `type`: ClassTag[?]): T = new String(raw, UTF_8).asInstanceOf[T]
    override def serializePath[T](t: T, `type`: ClassTag[?]): String = t.toString
    override def deserializePath[T](raw: String, `type`: ClassTag[?]): T = raw.asInstanceOf[T]
    override def serializeParam[T](value: T, `type`: ClassTag[?]): List[String] = List(value.toString)
    override def deserializeParam[T](values: List[String], `type`: ClassTag[?]): T =
      (if (`type` == scala.reflect.classTag[Int]) values.head.toInt else values.head).asInstanceOf[T]
  }

  private class InMemoryTransport extends McpStatelessServerTransport {
    var handler: McpStatelessServerHandler = null

    override def setMcpHandler(handler: McpStatelessServerHandler): Unit = this.handler = handler

    override def closeGracefully(): Mono[Void] = Mono.empty()
  }
}
