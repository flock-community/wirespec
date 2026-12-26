package community.flock.wirespec.integration.mcp.extension

import community.flock.wirespec.compiler.core.emit.PackageName
import community.flock.wirespec.compiler.core.ir.IR
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.ir.Package
import community.flock.wirespec.compiler.core.ir.RawElement
import community.flock.wirespec.compiler.core.ir.File as LanguageFile

/** Java uses the official Java SDK, `io.modelcontextprotocol.sdk:mcp`. */
internal object JavaMcp : McpDialect {

    override fun extend(ir: IR, packageName: PackageName, server: McpServer, tools: List<McpTool>): IR = ir + listOf(
        LanguageFile(Name.of(packageName.toDir() + MCP_DEFINITION), listOf(Package(packageName.value), mcpDefinition(server, tools))),
        LanguageFile(Name.of(packageName.toDir() + MCP_TOOLS), listOf(RawElement("package ${packageName.value};\n\n$SOURCE\n"))),
        javaHandlers(packageName, tools),
    )

    private val SOURCE = """
        |import community.flock.wirespec.java.Wirespec;
        |import io.modelcontextprotocol.common.McpTransportContext;
        |import io.modelcontextprotocol.json.McpJsonDefaults;
        |import io.modelcontextprotocol.json.McpJsonMapper;
        |import io.modelcontextprotocol.server.McpServer;
        |import io.modelcontextprotocol.server.McpStatelessAsyncServer;
        |import io.modelcontextprotocol.server.McpStatelessServerFeatures.AsyncToolSpecification;
        |import io.modelcontextprotocol.spec.McpSchema;
        |import io.modelcontextprotocol.spec.McpStatelessServerTransport;
        |import java.io.ByteArrayOutputStream;
        |import java.io.IOException;
        |import java.io.UncheckedIOException;
        |import java.nio.charset.StandardCharsets;
        |import java.util.ArrayList;
        |import java.util.Base64;
        |import java.util.LinkedHashMap;
        |import java.util.List;
        |import java.util.Map;
        |import java.util.Objects;
        |import java.util.Optional;
        |import java.util.Set;
        |import java.util.TreeMap;
        |import java.util.UUID;
        |import java.util.function.Function;
        |import reactor.core.publisher.Mono;
        |
        |/**
        | * The endpoints of the contract as tools for the MCP Java SDK.
        | *
        | * A tool calls its endpoint through the transportation, with the headers that the given function takes from the
        | * context of the MCP request, such as the credentials of the caller. When the transportation fails, the client is only
        | * told that the call failed: log the cause in the transportation.
        | */
        |public final class McpTools {
        |  private static final Set<String> IMAGES = Set.of("image/png", "image/jpeg", "image/gif", "image/webp");
        |
        |  private final McpJsonMapper json = McpJsonDefaults.getMapper();
        |  private final Wirespec.Transportation transportation;
        |  private final Function<McpTransportContext, Map<String, List<String>>> headers;
        |
        |  public McpTools(Wirespec.Transportation transportation, Function<McpTransportContext, Map<String, List<String>>> headers) {
        |    this.transportation = transportation;
        |    this.headers = headers;
        |  }
        |
        |  /** A server with only these tools, that answers what the transport receives. */
        |  public McpStatelessAsyncServer server(McpStatelessServerTransport transport) {
        |    McpDefinition.Server server = McpDefinition.server();
        |    return McpServer.async(transport)
        |      .serverInfo(server.name(), server.version())
        |      .instructions(server.instructions().orElse(null))
        |      .capabilities(McpSchema.ServerCapabilities.builder().tools(false).build())
        |      .tools(tools())
        |      .build();
        |  }
        |
        |  /** The tools, to add to a server of your own. */
        |  public List<AsyncToolSpecification> tools() {
        |    return McpDefinition.tools().stream()
        |      .map(tool -> new AsyncToolSpecification(definition(tool), (context, request) -> call(tool, Objects.requireNonNullElse(request.arguments(), Map.of()), headers.apply(context))))
        |      .toList();
        |  }
        |
        |  private McpSchema.Tool definition(McpDefinition.Tool tool) {
        |    try {
        |      return json.readValue(tool.definition(), McpSchema.Tool.class);
        |    } catch (IOException e) {
        |      throw new UncheckedIOException(e);
        |    }
        |  }
        |
        |  private Mono<McpSchema.CallToolResult> call(McpDefinition.Tool tool, Map<String, Object> arguments, Map<String, List<String>> headers) {
        |    return Mono.fromCallable(() -> request(tool, arguments, headers))
        |      .flatMap(request -> Mono.fromFuture(() -> transportation.transport(request)))
        |      .map(response -> result(tool, response))
        |      .onErrorResume(InvalidArgument.class, e -> Mono.just(result(true, text(e.getMessage()))))
        |      .onErrorResume(Exception.class, e -> Mono.just(result(true, text("The call failed, it may or may not have been carried out"))));
        |  }
        |
        |  private Wirespec.RawRequest request(McpDefinition.Tool tool, Map<String, Object> given, Map<String, List<String>> callerHeaders) {
        |    Map<String, Object> arguments = new LinkedHashMap<>(given);
        |    arguments.values().removeIf(Objects::isNull);
        |    List<String> missing = tool.required().stream().filter(name -> !arguments.containsKey(name)).toList();
        |    if (!missing.isEmpty()) {
        |      throw new InvalidArgument("Missing arguments: " + String.join(", ", missing));
        |    }
        |    List<String> unknown = arguments.keySet().stream().filter(name -> !tool.arguments().contains(name)).toList();
        |    if (!unknown.isEmpty()) {
        |      throw new InvalidArgument("Unknown arguments: " + String.join(", ", unknown));
        |    }
        |    // The name of a header is not case-sensitive, so a header of the caller replaces an argument
        |    Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        |    headers.putAll(values(tool.headers(), arguments));
        |    Optional<byte[]> body = Optional.empty();
        |    if (arguments.containsKey("body")) {
        |      String boundary = "wirespec-" + UUID.randomUUID();
        |      boolean isForm = tool.contentType().filter("multipart/form-data"::equals).isPresent();
        |      headers.put("Content-Type", List.of(tool.contentType().orElseThrow() + (isForm ? "; boundary=" + boundary : "")));
        |      body = Optional.of(isForm ? form(tool, arguments.get("body"), boundary) : (tool.isText() ? string(arguments.get("body")) : write(arguments.get("body"))).getBytes(StandardCharsets.UTF_8));
        |    }
        |    headers.putAll(callerHeaders);
        |    return new Wirespec.RawRequest(tool.method(), tool.path().stream().map(segment -> segment(segment, arguments)).toList(), values(tool.queries(), arguments), headers, body);
        |  }
        |
        |  /** A blank value, or one that means another folder, would make the path that of another endpoint. */
        |  private String segment(String segment, Map<String, Object> arguments) {
        |    if (!segment.startsWith("{")) {
        |      return segment;
        |    }
        |    String name = segment.substring(1, segment.length() - 1);
        |    String value = string(arguments.get(name));
        |    if (value.isBlank() || value.equals(".") || value.equals("..")) {
        |      throw new InvalidArgument(name + " cannot be \"" + value + "\"");
        |    }
        |    return value;
        |  }
        |
        |  private Map<String, List<String>> values(List<String> names, Map<String, Object> arguments) {
        |    Map<String, List<String>> values = new LinkedHashMap<>();
        |    names.stream().filter(arguments::containsKey).forEach(name -> values.put(name, list(arguments.get(name)).stream().map(this::string).toList()));
        |    return values;
        |  }
        |
        |  private static List<?> list(Object value) {
        |    return value instanceof List<?> list ? list.stream().filter(Objects::nonNull).toList() : List.of(value);
        |  }
        |
        |  private String string(Object value) {
        |    return value instanceof String string ? string : write(value);
        |  }
        |
        |  private String write(Object value) {
        |    try {
        |      return json.writeValueAsString(value);
        |    } catch (IOException e) {
        |      throw new UncheckedIOException(e);
        |    }
        |  }
        |
        |  private byte[] form(McpDefinition.Tool tool, Object body, String boundary) {
        |    if (!(body instanceof Map<?, ?> fields)) {
        |      throw new InvalidArgument("body is no object");
        |    }
        |    ByteArrayOutputStream form = new ByteArrayOutputStream();
        |    fields.forEach((key, value) -> {
        |      String name = String.valueOf(key);
        |      if (value != null && tool.files().contains(name)) {
        |        list(value).forEach(file -> part(form, boundary, name, file));
        |      } else if (value != null) {
        |        part(form, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + quoted(name) + "\"\r\n\r\n", string(value).getBytes(StandardCharsets.UTF_8));
        |      }
        |    });
        |    form.writeBytes(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        |    return form.toByteArray();
        |  }
        |
        |  private static void part(ByteArrayOutputStream form, String boundary, String field, Object file) {
        |    if (!(file instanceof Map<?, ?> map) || !(map.get("name") instanceof String name) || !(map.get("contentBase64") instanceof String content)) {
        |      throw new InvalidArgument(field + " needs a name and contentBase64");
        |    }
        |    try {
        |      part(
        |        form,
        |        "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + quoted(field) + "\"; filename=\"" + quoted(name) + "\"\r\nContent-Type: application/octet-stream\r\n\r\n",
        |        Base64.getDecoder().decode(content.replaceAll("\\s", ""))
        |      );
        |    } catch (IllegalArgumentException e) {
        |      throw new InvalidArgument(field + ".contentBase64 is not valid base64");
        |    }
        |  }
        |
        |  private static void part(ByteArrayOutputStream form, String head, byte[] content) {
        |    form.writeBytes(head.getBytes(StandardCharsets.UTF_8));
        |    form.writeBytes(content);
        |    form.writeBytes("\r\n".getBytes(StandardCharsets.UTF_8));
        |  }
        |
        |  /** As a browser writes a name between quotes. */
        |  private static String quoted(String value) {
        |    return value.replace("\"", "%22").replace("\r", "%0D").replace("\n", "%0A");
        |  }
        |
        |  private static McpSchema.CallToolResult result(McpDefinition.Tool tool, Wirespec.RawResponse response) {
        |    byte[] body = response.body().orElse(new byte[0]);
        |    String status = "HTTP " + response.statusCode();
        |    if (response.statusCode() < 200 || response.statusCode() > 299) {
        |      return result(true, text((status + " " + new String(body, StandardCharsets.UTF_8)).trim()));
        |    }
        |    List<McpSchema.Content> content = new ArrayList<>();
        |    content.add(body.length == 0 ? text("Done (" + status + ")") : content(tool, body, header(response, "Content-Type").map(it -> it.get(0)).orElse("application/json")));
        |    tool.responseHeaders().forEach(name -> header(response, name).ifPresent(values -> content.add(text(name + ": " + String.join(", ", values)))));
        |    return result(false, content.toArray(McpSchema.Content[]::new));
        |  }
        |
        |  private static McpSchema.Content content(McpDefinition.Tool tool, byte[] body, String contentType) {
        |    String type = contentType.split(";")[0].trim().toLowerCase();
        |    if (type.startsWith("text/") || type.equals("application/json") || type.equals("application/xml") || type.endsWith("+json")) {
        |      return text(new String(body, StandardCharsets.UTF_8));
        |    }
        |    String base64 = Base64.getEncoder().encodeToString(body);
        |    return IMAGES.contains(type)
        |      ? McpSchema.ImageContent.builder(base64, type).build()
        |      : McpSchema.EmbeddedResource.builder(McpSchema.BlobResourceContents.builder("tool://" + tool.name(), base64).mimeType(type).build()).build();
        |  }
        |
        |  private static Optional<List<String>> header(Wirespec.RawResponse response, String name) {
        |    return response.headers().entrySet().stream().filter(it -> it.getKey().equalsIgnoreCase(name) && !it.getValue().isEmpty()).map(Map.Entry::getValue).findFirst();
        |  }
        |
        |  private static McpSchema.Content text(String text) {
        |    return McpSchema.TextContent.builder(text).build();
        |  }
        |
        |  private static McpSchema.CallToolResult result(boolean isError, McpSchema.Content... content) {
        |    return McpSchema.CallToolResult.builder(List.of(content)).isError(isError).build();
        |  }
        |
        |  /** The model gets to see the message, so it can correct the call. */
        |  private static final class InvalidArgument extends RuntimeException {
        |    private InvalidArgument(String message) {
        |      super(message);
        |    }
        |  }
        |}
    """.trimMargin()
}
