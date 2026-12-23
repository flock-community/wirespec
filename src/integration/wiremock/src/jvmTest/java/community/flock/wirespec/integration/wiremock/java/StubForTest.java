package community.flock.wirespec.integration.wiremock.java;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import community.flock.wirespec.integration.jackson.v2.java.WirespecSerialization;
import community.flock.wirespec.integration.wiremock.java.generated.endpoint.GetTodoById;
import community.flock.wirespec.integration.wiremock.java.generated.endpoint.GetTodoProblem;
import community.flock.wirespec.integration.wiremock.java.generated.endpoint.GetTodos;
import community.flock.wirespec.integration.wiremock.java.generated.model.Error;
import community.flock.wirespec.integration.wiremock.java.generated.model.TodoDto;
import community.flock.wirespec.java.Wirespec;
import community.flock.wirespec.java.serde.ContentSerialization;
import community.flock.wirespec.java.serde.ContentTypeSerializationResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.lang.reflect.Type;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Optional;

import static community.flock.wirespec.integration.wiremock.java.WirespecWireMock.wirespec;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class StubForTest {

    private WireMockServer server;
    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    public void startServer() {
        server = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
        server.start();
    }

    @AfterEach
    public void stopServer() {
        server.stop();
    }

    @Test
    public void stubsStaticPathEndpoint() throws Exception {
        List<TodoDto> todos = List.of(new TodoDto("1", "Buy milk", false));

        server.stubFor(wirespec(GetTodos.api).willReturn(new GetTodos.Response200(todos)));

        HttpResponse<String> response = get("/api/todos");

        assertEquals(200, response.statusCode());
        assertEquals("[{\"id\":\"1\",\"name\":\"Buy milk\",\"done\":false}]", response.body());
    }

    @Test
    public void stubsTemplatedPathEndpointWithExplicitServerAndCustomSerialization() throws Exception {
        TodoDto todo = new TodoDto("abc", "Walk dog", true);
        var serialization = new WirespecSerialization(new ObjectMapper());

        server.stubFor(wirespec(GetTodoById.api)
                .willReturn(new GetTodoById.Response200(todo), serialization));

        HttpResponse<String> response = get("/api/todos/abc");

        assertEquals(200, response.statusCode());
        assertEquals("{\"id\":\"abc\",\"name\":\"Walk dog\",\"done\":true}", response.body());
    }

    @Test
    public void stubsNon2xxResponse() throws Exception {
        Error err = new Error(404L, "not found");

        server.stubFor(wirespec(GetTodoById.api).willReturn(new GetTodoById.Response404(err)));

        HttpResponse<String> response = get("/api/todos/anything");

        assertEquals(404, response.statusCode());
        assertTrue(response.body().contains("not found"));
    }

    @Test
    public void stubsAResponsePerContentTypeChosenByTheAcceptHeaderOfTheRequest() throws Exception {
        WirespecSerialization json = new WirespecSerialization(new ObjectMapper());
        ContentTypeSerializationResolver resolver = new ContentTypeSerializationResolver(
                new ContentSerialization("application/json", json),
                new ContentSerialization("application/vnd.reversed", new ReversedSerialization(json))
        );
        String body = "{\"id\":\"abc\",\"name\":\"Walk dog\",\"done\":true}";

        wirespec(GetTodoById.api)
                .willReturnPerContentType(new GetTodoById.Response200(new TodoDto("abc", "Walk dog", true)), resolver)
                .forEach(server::stubFor);

        HttpResponse<String> reversed = get("/api/todos/abc", "application/vnd.reversed");
        assertEquals(new StringBuilder(body).reverse().toString(), reversed.body());
        assertEquals("application/vnd.reversed", reversed.headers().firstValue("Content-Type").orElse(null));

        HttpResponse<String> defaulted = get("/api/todos/abc");
        assertEquals(body, defaulted.body());
        assertEquals("application/json", defaulted.headers().firstValue("Content-Type").orElse(null));
    }

    @Test
    public void keepsTheContentTypeAResponseDeclaresAndOnlyThatOne() throws Exception {
        assertEquals(List.of("application/problem+json"), contentTypesOf(Optional.of("application/problem+json")));
        assertEquals(List.of("application/json"), contentTypesOf(Optional.empty()));
    }

    private List<String> contentTypesOf(Optional<String> declared) throws Exception {
        ContentTypeSerializationResolver resolver = new ContentTypeSerializationResolver(
                new ContentSerialization("application/json", new WirespecSerialization(new ObjectMapper())));
        server.resetAll();
        wirespec(GetTodoProblem.api)
                .willReturnPerContentType(new GetTodoProblem.Response200(declared, new TodoDto("abc", "Walk dog", true)), resolver)
                .forEach(server::stubFor);
        return get("/api/problems/abc").headers().allValues("Content-Type");
    }

    private HttpResponse<String> get(String path, String accept) throws Exception {
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(server.baseUrl() + path)).header("Accept", accept).GET().build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static byte[] reverse(byte[] bytes) {
        byte[] reversed = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) reversed[i] = bytes[bytes.length - 1 - i];
        return reversed;
    }

    /**
     * JSON written backwards: a content type that is not JSON.
     */
    private record ReversedSerialization(Wirespec.Serialization json) implements Wirespec.Serialization {
        @Override public <T> byte[] serializeBody(T t, Type type) { return reverse(json.serializeBody(t, type)); }
        @Override public <T> T deserializeBody(byte[] raw, Type type) { return json.deserializeBody(reverse(raw), type); }
        @Override public <T> String serializePath(T t, Type type) { return json.serializePath(t, type); }
        @Override public <T> T deserializePath(String raw, Type type) { return json.deserializePath(raw, type); }
        @Override public <T> List<String> serializeParam(T value, Type type) { return json.serializeParam(value, type); }
        @Override public <T> T deserializeParam(List<String> values, Type type) { return json.deserializeParam(values, type); }
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(server.baseUrl() + path))
                .GET()
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
