package community.flock.wirespec.integration.spring.java.client;

import com.github.tomakehurst.wiremock.WireMockServer;
import community.flock.wirespec.integration.jackson.v3.java.WirespecSerialization;
import community.flock.wirespec.integration.spring.java.generated.endpoint.DeletePet;
import community.flock.wirespec.integration.spring.java.generated.endpoint.RequestParrot;
import community.flock.wirespec.integration.spring.java.generated.model.Error;
import community.flock.wirespec.integration.spring.java.generated.model.RequestBodyParrot;
import community.flock.wirespec.java.Wirespec;
import community.flock.wirespec.java.serde.ContentSerialization;
import community.flock.wirespec.java.serde.ContentTypeSerializationResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Type;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.jsonResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The client is compiled against Spring Framework 6, where {@code HttpHeaders} is a {@code Map}, and
 * must keep working on Spring Framework 7, where it no longer is.
 */
class WirespecWebClientTest {

    private final WireMockServer server = new WireMockServer(options().dynamicPort());

    private WirespecWebClient client;

    @BeforeEach
    void start() {
        server.start();
        client = wirespecWebClient(WebClient.create(server.baseUrl()));
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    private static WirespecWebClient wirespecWebClient(WebClient webClient) {
        return new WirespecWebClient(webClient, new WirespecSerialization(JsonMapper.builder().build()));
    }

    @Test
    void readsTheStatusHeadersAndBodyOfAResponse() throws Exception {
        server.stubFor(post(urlPathEqualTo("/api/parrot")).willReturn(
                okJson("{\"number\": 1, \"string\": \"test\"}")
                        .withHeader("X-Request-ID", "request-123")
                        .withHeader("RanDoMHeADer", "header-456")
        ));
        RequestBodyParrot body = new RequestBodyParrot(1L, "test");

        Wirespec.Response<?> response = client
                .send(new RequestParrot.Request(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), body))
                .get(10, TimeUnit.SECONDS);

        assertEquals(
                new RequestParrot.Response200(Optional.of("request-123"), Optional.of("header-456"), Optional.empty(), Optional.empty(), body),
                response
        );
    }

    @Test
    void readsAResponseWithoutABody() throws Exception {
        server.stubFor(delete(urlPathEqualTo("/pet/1")).willReturn(aResponse().withStatus(400)));

        Wirespec.Response<?> response = client
                .send(new DeletePet.Request(1L, Optional.empty()))
                .get(10, TimeUnit.SECONDS);

        assertEquals(new DeletePet.Response400(), response);
    }

    @Test
    void readsAnErrorResponseThatAFilterRaisesAsAWebClientResponseException() throws Exception {
        server.stubFor(post(urlPathEqualTo("/api/parrot")).willReturn(jsonResponse("{\"code\": 500, \"description\": \"boom\"}", 500)));
        ExchangeFilterFunction raiseErrors = ExchangeFilterFunction.ofResponseProcessor(response -> response.statusCode().isError()
                ? response.createException().flatMap(Mono::<ClientResponse>error)
                : Mono.just(response));
        WirespecWebClient filteringClient = wirespecWebClient(WebClient.builder().baseUrl(server.baseUrl()).filter(raiseErrors).build());

        Wirespec.Response<?> response = filteringClient
                .send(new RequestParrot.Request(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), new RequestBodyParrot(1L, "test")))
                .get(10, TimeUnit.SECONDS);

        assertEquals(new RequestParrot.Response500(new Error(500L, "boom")), response);
    }

    @Test
    void writesARequestWithTheFirstSerializationAndReadsAResponseByItsContentType() throws Exception {
        server.stubFor(post(urlPathEqualTo("/api/parrot")).willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/vnd.reversed")
                .withBody(reverse("{\"number\":2,\"string\":\"reversed\"}"))));
        WirespecSerialization json = new WirespecSerialization(JsonMapper.builder().build());
        WirespecWebClient resolvingClient = new WirespecWebClient(
                WebClient.create(server.baseUrl()),
                new ContentTypeSerializationResolver(
                        new ContentSerialization("application/json", json),
                        new ContentSerialization("application/vnd.reversed", new ReversedSerialization(json))
                )
        );

        Wirespec.Response<?> response = resolvingClient
                .send(new RequestParrot.Request(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), new RequestBodyParrot(1L, "test")))
                .get(10, TimeUnit.SECONDS);

        assertEquals(new RequestBodyParrot(2L, "reversed"), ((RequestParrot.Response200) response).body());
        server.verify(postRequestedFor(urlPathEqualTo("/api/parrot")).withHeader("Content-Type", equalTo("application/json")));
    }

    private static String reverse(String value) {
        return new StringBuilder(value).reverse().toString();
    }

    private static byte[] reverse(byte[] bytes) {
        byte[] reversed = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) reversed[i] = bytes[bytes.length - 1 - i];
        return reversed;
    }

    /**
     * JSON written backwards: a content type no codec of Spring knows.
     */
    private record ReversedSerialization(Wirespec.Serialization json) implements Wirespec.Serialization {
        @Override public <T> byte[] serializeBody(T t, Type type) { return reverse(json.serializeBody(t, type)); }
        @Override public <T> T deserializeBody(byte[] raw, Type type) { return json.deserializeBody(reverse(raw), type); }
        @Override public <T> String serializePath(T t, Type type) { return json.serializePath(t, type); }
        @Override public <T> T deserializePath(String raw, Type type) { return json.deserializePath(raw, type); }
        @Override public <T> List<String> serializeParam(T value, Type type) { return json.serializeParam(value, type); }
        @Override public <T> T deserializeParam(List<String> values, Type type) { return json.deserializeParam(values, type); }
    }
}
