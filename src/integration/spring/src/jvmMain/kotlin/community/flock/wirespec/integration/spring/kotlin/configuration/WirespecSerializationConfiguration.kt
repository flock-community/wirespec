package community.flock.wirespec.integration.spring.kotlin.configuration

import community.flock.wirespec.integration.spring.kotlin.web.WirespecResponseBodyAdvice
import community.flock.wirespec.kotlin.Wirespec.Serialization
import community.flock.wirespec.kotlin.serde.ContentSerialization
import community.flock.wirespec.kotlin.serde.ContentTypeSerializationResolver
import community.flock.wirespec.kotlin.serde.DefaultParamSerialization
import community.flock.wirespec.kotlin.serde.SerializationResolver
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType

/**
 * Entry point imported by `@EnableWirespecController`. The Wirespec [community.flock.wirespec.kotlin.Wirespec.Serialization] bean
 * and the multipart `WirespecJsonMapper` bean are contributed by one of the two
 * version-conditional configurations below, so the integration runs on both Spring Boot 3
 * (Jackson 2) and Spring Boot 4 (Jackson 3). Jackson 3 takes precedence when both are present.
 *
 * The controllers and the WebClient choose the serialization of each message with the [SerializationResolver] bean:
 * by default the JSON serialization for every message. To serve more content types, declare a [SerializationResolver]
 * bean of your own with `@Primary`.
 */
@Configuration
@Import(
    WirespecResponseBodyAdvice::class,
    WirespecWebMvcConfiguration::class,
    WirespecNativeConfiguration::class,
    WirespecJackson3Configuration::class,
    WirespecJackson2Configuration::class,
)
public open class WirespecSerializationConfiguration {

    @Bean
    public open fun queryParamSerde(): DefaultParamSerialization = DefaultParamSerialization()

    @Bean
    public open fun wirespecSerializationResolver(serialization: Serialization): SerializationResolver = ContentTypeSerializationResolver(ContentSerialization(MediaType.APPLICATION_JSON_VALUE, serialization))
}
