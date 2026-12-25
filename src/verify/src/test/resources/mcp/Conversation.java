import com.acme.petstore.McpTools;
import community.flock.wirespec.java.Wirespec;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.server.McpStatelessServerHandler;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpStatelessServerTransport;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import reactor.core.publisher.Mono;

/** Sends every request of a file to the generated server, and writes a line with the result of each. */
public class Conversation {

  private static final McpJsonMapper json = McpJsonDefaults.getMapper();

  public static void main(String[] args) throws Exception {
    InMemoryTransport transport = new InMemoryTransport();
    new McpTools(Conversation::answer, context -> Map.of("Authorization", List.of(String.valueOf(context.get("authorization"))))).server(transport);
    McpTransportContext context = McpTransportContext.create(Map.of("authorization", "Bearer token"));
    for (String line : Files.readAllLines(Path.of(args[0]))) {
      McpSchema.JSONRPCRequest message = json.readValue(line, McpSchema.JSONRPCRequest.class);
      McpSchema.JSONRPCResponse response = transport.handler.handleRequest(context, message).block();
      System.out.println("result: " + json.writeValueAsString(response.result()));
    }
  }

  private static CompletableFuture<Wirespec.RawResponse> answer(Wirespec.RawRequest request) {
    return switch (request.path().get(request.path().size() - 1)) {
      case "broken" -> CompletableFuture.failedFuture(new IllegalStateException("db.internal is down"));
      case "forbidden" -> response(403, "text/plain", "No access".getBytes(StandardCharsets.UTF_8));
      case "empty" -> CompletableFuture.completedFuture(new Wirespec.RawResponse(204, Map.of(), Optional.empty()));
      case "photo.png" -> response(200, "image/png", new byte[] {-1, 0, 1});
      case "photo.pdf" -> response(200, "application/pdf", new byte[] {-1, 0, 1, 2});
      default -> response(200, "text/plain;charset=UTF-8", echo(request).getBytes(StandardCharsets.UTF_8));
    };
  }

  private static CompletableFuture<Wirespec.RawResponse> response(int status, String contentType, byte[] body) {
    return CompletableFuture.completedFuture(new Wirespec.RawResponse(status, Map.of("content-type", List.of(contentType), "X-Total", List.of("7")), Optional.of(body)));
  }

  private static String echo(Wirespec.RawRequest request) {
    StringBuilder echo = new StringBuilder(request.method() + " " + String.join("|", request.path()) + "\n");
    new TreeMap<>(request.queries()).forEach((name, values) -> echo.append("?" + name + "=" + String.join("|", values) + "\n"));
    new TreeMap<>(request.headers()).forEach((name, values) -> echo.append(name + ": " + String.join("|", values) + "\n"));
    return echo + request.body().map(it -> new String(it, StandardCharsets.UTF_8)).orElse("no body");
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
