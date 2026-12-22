package community.flock.wirespec.integration.spring.kotlin.it.controller

import community.flock.wirespec.integration.spring.kotlin.application.Application
import community.flock.wirespec.integration.spring.kotlin.application.WebTestClientConfig
import community.flock.wirespec.kotlin.Wirespec
import community.flock.wirespec.kotlin.serde.ContentSerialization
import community.flock.wirespec.kotlin.serde.ContentTypeSerializationResolver
import community.flock.wirespec.kotlin.serde.SerializationResolver
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import kotlin.reflect.KType
import kotlin.test.assertEquals

@SpringBootTest(classes = [Application::class])
@Import(WebTestClientConfig::class, ContentTypeSerializationTest.Config::class)
class ContentTypeSerializationTest {

    @Autowired
    lateinit var client: WebTestClient

    @Test
    fun `a request is read by its content type and a response written in the type it accepts`() {
        client.post().uri("/api/parrot")
            .contentType(REVERSED)
            .accept(REVERSED)
            .bodyValue(BODY.reversed())
            .exchange()
            .expectStatus().isOk()
            .expectHeader().contentType(REVERSED)
            .expectBody(String::class.java).value { assertEquals(BODY.reversed(), it) }
    }

    @Test
    fun `a response is written in the type the request accepts, whatever the type of the request`() {
        client.post().uri("/api/parrot")
            .contentType(MediaType.APPLICATION_JSON)
            .accept(MediaType.APPLICATION_XML, REVERSED)
            .bodyValue(BODY)
            .exchange()
            .expectStatus().isOk()
            .expectHeader().contentType(REVERSED)
            .expectBody(String::class.java).value { assertEquals(BODY.reversed(), it) }
    }

    @Test
    fun `a response is written as JSON when the request accepts no type of the resolver`() {
        client.post().uri("/api/parrot")
            .contentType(REVERSED)
            .accept(MediaType.APPLICATION_XML)
            .bodyValue(BODY.reversed())
            .exchange()
            .expectStatus().isOk()
            .expectHeader().contentType(MediaType.APPLICATION_JSON)
            .expectBody().json(BODY)
    }

    @TestConfiguration
    open class Config {
        @Bean
        @Primary
        open fun reversedSerializationResolver(serialization: Wirespec.Serialization): SerializationResolver = ContentTypeSerializationResolver(
            ContentSerialization(MediaType.APPLICATION_JSON_VALUE, serialization),
            ContentSerialization(REVERSED.toString(), ReversedSerialization(serialization)),
        )
    }

    /** JSON written backwards: a content type no message converter of Spring knows. */
    class ReversedSerialization(private val json: Wirespec.Serialization) : Wirespec.Serialization by json {
        override fun <T : Any> serializeBody(t: T, type: KType): ByteArray = json.serializeBody(t, type).reversedArray()
        override fun <T : Any> deserializeBody(raw: ByteArray, type: KType): T = json.deserializeBody(raw.reversedArray(), type)
    }

    companion object {
        val REVERSED = MediaType("application", "vnd.reversed")
        const val BODY = """{"number":1,"string":"test"}"""
    }
}
