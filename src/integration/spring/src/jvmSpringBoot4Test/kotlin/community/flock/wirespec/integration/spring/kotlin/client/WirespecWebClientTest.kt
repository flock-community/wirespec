package community.flock.wirespec.integration.spring.kotlin.client

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.delete
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.jsonResponse
import com.github.tomakehurst.wiremock.client.WireMock.okJson
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import community.flock.wirespec.integration.jackson.v3.kotlin.WirespecSerialization
import community.flock.wirespec.integration.spring.kotlin.generated.endpoint.DeletePet
import community.flock.wirespec.integration.spring.kotlin.generated.endpoint.RequestParrot
import community.flock.wirespec.integration.spring.kotlin.generated.model.Error
import community.flock.wirespec.integration.spring.kotlin.generated.model.RequestBodyParrot
import community.flock.wirespec.kotlin.Wirespec
import community.flock.wirespec.kotlin.serde.ContentSerialization
import community.flock.wirespec.kotlin.serde.ContentTypeSerializationResolver
import kotlinx.coroutines.runBlocking
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.ExchangeFilterFunction
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import tools.jackson.module.kotlin.jsonMapper
import tools.jackson.module.kotlin.kotlinModule
import kotlin.reflect.KType
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The client is compiled against Spring Framework 6, where `HttpHeaders` is a `Map`, and must keep
 * working on Spring Framework 7, where it no longer is.
 */
class WirespecWebClientTest {

    private val server = WireMockServer(options().dynamicPort())

    private val client by lazy { wirespecWebClient(WebClient.create(server.baseUrl())) }

    private fun wirespecWebClient(webClient: WebClient) = WirespecWebClient(
        client = webClient,
        wirespecSerde = WirespecSerialization(jsonMapper { addModule(kotlinModule()) }),
    )

    @BeforeTest
    fun start() = server.start()

    @AfterTest
    fun stop() = server.stop()

    @Test
    fun `reads the status, headers and body of a response`(): Unit = runBlocking {
        server.stubFor(
            post(urlPathEqualTo("/api/parrot")).willReturn(
                okJson("""{"number": 1, "string": "test"}""")
                    .withHeader("X-Request-ID", "request-123")
                    .withHeader("RanDoMHeADer", "header-456"),
            ),
        )

        val response = client.send<RequestParrot.Request, RequestParrot.Response<*>>(
            RequestParrot.Request(
                queryParam = null,
                RanDoMQueRY = null,
                xRequestID = null,
                RanDoMHeADer = null,
                body = RequestBodyParrot(number = 1, string = "test"),
            ),
        )

        assertEquals(
            RequestParrot.Response200(
                xRequestID = "request-123",
                RanDoMHeADer = "header-456",
                queryParamParrot = null,
                RanDoMQueRYParrot = null,
                body = RequestBodyParrot(number = 1, string = "test"),
            ),
            response,
        )
    }

    @Test
    fun `reads a response without a body`(): Unit = runBlocking {
        server.stubFor(delete(urlPathEqualTo("/pet/1")).willReturn(aResponse().withStatus(400)))

        val response = client.send<DeletePet.Request, DeletePet.Response<*>>(DeletePet.Request(petId = 1, api_key = null))

        assertEquals(DeletePet.Response400, response)
    }

    @Test
    fun `reads an error response that a filter raises as a WebClientResponseException`(): Unit = runBlocking {
        server.stubFor(post(urlPathEqualTo("/api/parrot")).willReturn(jsonResponse("""{"code": 500, "description": "boom"}""", 500)))
        val raiseErrors = ExchangeFilterFunction.ofResponseProcessor { response ->
            if (response.statusCode().isError) response.createException().flatMap { Mono.error<ClientResponse>(it) } else Mono.just(response)
        }
        val filteringClient = wirespecWebClient(WebClient.builder().baseUrl(server.baseUrl()).filter(raiseErrors).build())

        val response = filteringClient.send<RequestParrot.Request, RequestParrot.Response<*>>(
            RequestParrot.Request(
                queryParam = null,
                RanDoMQueRY = null,
                xRequestID = null,
                RanDoMHeADer = null,
                body = RequestBodyParrot(number = 1, string = "test"),
            ),
        )

        assertEquals(RequestParrot.Response500(Error(code = 500, description = "boom")), response)
    }

    @Test
    fun `writes a request with the first serialization and reads a response by its content type`(): Unit = runBlocking {
        server.stubFor(
            post(urlPathEqualTo("/api/parrot")).willReturn(
                aResponse().withStatus(200).withHeader("Content-Type", "application/vnd.reversed").withBody("""{"number":2,"string":"reversed"}""".reversed()),
            ),
        )
        val json = WirespecSerialization(jsonMapper { addModule(kotlinModule()) })
        val resolvingClient = WirespecWebClient(
            client = WebClient.create(server.baseUrl()),
            serializationResolver = ContentTypeSerializationResolver(
                ContentSerialization("application/json", json),
                ContentSerialization("application/vnd.reversed", ReversedSerialization(json)),
            ),
        )

        val response = resolvingClient.send<RequestParrot.Request, RequestParrot.Response<*>>(
            RequestParrot.Request(
                queryParam = null,
                RanDoMQueRY = null,
                xRequestID = null,
                RanDoMHeADer = null,
                body = RequestBodyParrot(number = 1, string = "test"),
            ),
        )

        assertEquals(RequestBodyParrot(number = 2, string = "reversed"), (response as RequestParrot.Response200).body)
        server.verify(postRequestedFor(urlPathEqualTo("/api/parrot")).withHeader("Content-Type", equalTo("application/json")))
    }

    /** JSON written backwards: a content type no codec of Spring knows. */
    private class ReversedSerialization(private val json: Wirespec.Serialization) : Wirespec.Serialization by json {
        override fun <T : Any> serializeBody(t: T, type: KType): ByteArray = json.serializeBody(t, type).reversedArray()
        override fun <T : Any> deserializeBody(raw: ByteArray, type: KType): T = json.deserializeBody(raw.reversedArray(), type)
    }
}
