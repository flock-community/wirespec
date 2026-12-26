import com.acme.notes.McpHandlers;
import com.acme.notes.McpTools;
import com.acme.notes.endpoint.GetArchive;
import com.acme.notes.endpoint.GetLatestNote;
import com.acme.notes.endpoint.GetNote;
import com.acme.notes.endpoint.GetPicture;
import com.acme.notes.endpoint.PutNote;
import community.flock.wirespec.java.Wirespec;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.server.McpStatelessServerHandler;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpStatelessServerTransport;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import reactor.core.publisher.Mono;

/** Sends every request of a file to the generated server, whose tools call the handlers below. */
public class Handlers {

  public static void main(String[] args) throws Exception {
    McpJsonMapper json = McpJsonDefaults.getMapper();
    InMemoryTransport transport = new InMemoryTransport();
    new McpTools(new McpHandlers(List.of(new NoteController(), new FileController()), new TextSerialization()), context -> Map.of()).server(transport);
    for (String line : Files.readAllLines(Path.of(args[0]))) {
      McpSchema.JSONRPCRequest message = json.readValue(line, McpSchema.JSONRPCRequest.class);
      System.out.println("result: " + json.writeValueAsString(transport.handler.handleRequest(McpTransportContext.EMPTY, message).block().result()));
    }
  }

  private static final class NoteController implements GetNote.Handler, GetLatestNote.Handler, PutNote.Handler {
    @Override
    public CompletableFuture<GetNote.Response<?>> getNote(GetNote.Request request) {
      return switch (request.path().id()) {
        case "broken" -> throw new IllegalStateException("db.internal is down");
        case "none" -> CompletableFuture.completedFuture(new GetNote.Response404("No such note"));
        default -> CompletableFuture.completedFuture(new GetNote.Response200(3, "Note " + request.path().id() + ", lines " + request.queries().lines().orElse(null)));
      };
    }

    @Override
    public CompletableFuture<GetLatestNote.Response<?>> getLatestNote(GetLatestNote.Request request) {
      return CompletableFuture.completedFuture(new GetLatestNote.Response200("The latest note"));
    }

    @Override
    public CompletableFuture<PutNote.Response<?>> putNote(PutNote.Request request) {
      if (!request.body().equals("Milk & \"eggs\"") || !request.headers().Editor().equals(Optional.of("Ann"))) throw new IllegalStateException(request.toString());
      return CompletableFuture.completedFuture(new PutNote.Response204());
    }
  }

  private static final class FileController implements GetPicture.Handler, GetArchive.Handler {
    @Override
    public CompletableFuture<GetPicture.Response<?>> getPicture(GetPicture.Request request) {
      return CompletableFuture.completedFuture(new GetPicture.Response200("image/png", new byte[] {-1, 0, 1}));
    }

    @Override
    public CompletableFuture<GetArchive.Response<?>> getArchive(GetArchive.Request request) {
      return CompletableFuture.completedFuture(new GetArchive.Response200(new byte[] {-1, 0, 1, 2}));
    }
  }

  @SuppressWarnings("unchecked")
  private static final class TextSerialization implements Wirespec.Serialization {
    @Override
    public <T> byte[] serializeBody(T t, Type type) {
      return String.valueOf(t).getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public <T> T deserializeBody(byte[] raw, Type type) {
      return (T) new String(raw, StandardCharsets.UTF_8);
    }

    @Override
    public <T> String serializePath(T t, Type type) {
      return t.toString();
    }

    @Override
    public <T> T deserializePath(String raw, Type type) {
      return (T) raw;
    }

    @Override
    public <T> List<String> serializeParam(T value, Type type) {
      return List.of(value.toString());
    }

    @Override
    public <T> T deserializeParam(List<String> values, Type type) {
      return (T) (type.getTypeName().contains("Integer") ? (Object) Integer.valueOf(values.get(0)) : values.get(0));
    }
  }

  private static final class InMemoryTransport implements McpStatelessServerTransport {
    private McpStatelessServerHandler handler;

    @Override
    public void setMcpHandler(McpStatelessServerHandler handler) {
      this.handler = handler;
    }

    @Override
    public Mono<Void> closeGracefully() {
      return Mono.empty();
    }
  }
}
