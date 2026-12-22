package community.flock.wirespec.integration.spring.java.configuration;

import community.flock.wirespec.integration.spring.java.web.WirespecResponseBodyAdvice;
import community.flock.wirespec.java.Wirespec.Serialization;
import community.flock.wirespec.java.serde.ContentSerialization;
import community.flock.wirespec.java.serde.ContentTypeSerializationResolver;
import community.flock.wirespec.java.serde.SerializationResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;

/**
 * Entry point imported by {@code @EnableWirespecController}. The Wirespec Serialization
 * bean and the multipart WirespecJsonMapper bean are contributed by one of the two
 * version-conditional configurations, so the integration runs on both Spring Boot 3
 * (Jackson 2) and Spring Boot 4 (Jackson 3). Jackson 3 takes precedence when both are present.
 *
 * <p>The controllers and the WebClient choose the serialization of each message with the {@link SerializationResolver}
 * bean: by default the JSON serialization for every message. To serve more content types, declare a
 * {@link SerializationResolver} bean of your own with {@code @Primary}.
 */
@Configuration
@Import({
        WirespecResponseBodyAdvice.class,
        WirespecWebMvcConfiguration.class,
        WirespecNativeConfiguration.class,
        WirespecJackson3Configuration.class,
        WirespecJackson2Configuration.class,
})
public class WirespecSerializationConfiguration {

    @Bean
    public SerializationResolver wirespecSerializationResolver(Serialization serialization) {
        return new ContentTypeSerializationResolver(new ContentSerialization(MediaType.APPLICATION_JSON_VALUE, serialization));
    }
}
