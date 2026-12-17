package community.flock.wirespec.integration.spring.java.it.controller;

import community.flock.wirespec.integration.spring.java.application.Application;
import community.flock.wirespec.integration.spring.java.application.WebTestClientConfig;
import community.flock.wirespec.java.Wirespec;
import community.flock.wirespec.java.serde.ContentSerialization;
import community.flock.wirespec.java.serde.ContentTypeSerializationResolver;
import community.flock.wirespec.java.serde.SerializationResolver;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.lang.reflect.Type;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(classes = {Application.class})
@Import({WebTestClientConfig.class, ContentTypeSerializationTest.Config.class})
public class ContentTypeSerializationTest {

    static final MediaType REVERSED = new MediaType("application", "vnd.reversed");
    static final String BODY = "{\"number\":1,\"string\":\"test\"}";

    @Autowired
    private WebTestClient client;

    @Test
    public void aRequestIsReadByItsContentTypeAndAResponseWrittenInTheTypeItAccepts() {
        client.post().uri("/api/parrot")
                .contentType(REVERSED)
                .accept(REVERSED)
                .bodyValue(reverse(BODY))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType(REVERSED)
                .expectBody(String.class).value(body -> assertEquals(reverse(BODY), body));
    }

    @Test
    public void aResponseIsWrittenInTheTypeTheRequestAccepts() {
        client.post().uri("/api/parrot")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_XML, REVERSED)
                .bodyValue(BODY)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType(REVERSED)
                .expectBody(String.class).value(body -> assertEquals(reverse(BODY), body));
    }

    @Test
    public void aResponseIsWrittenAsJsonWhenTheRequestAcceptsNoTypeOfTheResolver() {
        client.post().uri("/api/parrot")
                .contentType(REVERSED)
                .accept(MediaType.APPLICATION_XML)
                .bodyValue(reverse(BODY))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectBody().json(BODY);
    }

    private static String reverse(String value) {
        return new StringBuilder(value).reverse().toString();
    }

    private static byte[] reverse(byte[] bytes) {
        byte[] reversed = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) reversed[i] = bytes[bytes.length - 1 - i];
        return reversed;
    }

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        SerializationResolver reversedSerializationResolver(Wirespec.Serialization serialization) {
            return new ContentTypeSerializationResolver(
                    new ContentSerialization(MediaType.APPLICATION_JSON_VALUE, serialization),
                    new ContentSerialization(REVERSED.toString(), new ReversedSerialization(serialization))
            );
        }
    }

    /**
     * JSON written backwards: a content type no message converter of Spring knows.
     */
    record ReversedSerialization(Wirespec.Serialization json) implements Wirespec.Serialization {
        @Override public <T> byte[] serializeBody(T t, Type type) { return reverse(json.serializeBody(t, type)); }
        @Override public <T> T deserializeBody(byte[] raw, Type type) { return json.deserializeBody(reverse(raw), type); }
        @Override public <T> String serializePath(T t, Type type) { return json.serializePath(t, type); }
        @Override public <T> T deserializePath(String raw, Type type) { return json.deserializePath(raw, type); }
        @Override public <T> List<String> serializeParam(T value, Type type) { return json.serializeParam(value, type); }
        @Override public <T> T deserializeParam(List<String> values, Type type) { return json.deserializeParam(values, type); }
    }
}
