package community.flock.wirespec.integration.spring.kotlin.client

import community.flock.wirespec.integration.spring.shared.filterNotEmpty
import community.flock.wirespec.kotlin.Wirespec
import community.flock.wirespec.kotlin.Wirespec.Serialization
import community.flock.wirespec.kotlin.serde.ContentSerialization
import community.flock.wirespec.kotlin.serde.ContentTypeSerializationResolver
import community.flock.wirespec.kotlin.serde.SerializationResolver
import kotlinx.coroutines.reactor.awaitSingle
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.WebClientResponseException
import org.springframework.web.reactive.function.client.bodyToMono
import reactor.core.publisher.Mono
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

public class WirespecWebClient(
    private val client: WebClient,
    private val serializationResolver: SerializationResolver,
) {
    /** Reads and writes every body with [wirespecSerde], as JSON. */
    public constructor(client: WebClient, wirespecSerde: Serialization) :
        this(client, ContentTypeSerializationResolver(ContentSerialization(MediaType.APPLICATION_JSON_VALUE, wirespecSerde)))

    private val toRequestCache = ConcurrentHashMap<Class<*>, Method>()
    private val fromResponseCache = ConcurrentHashMap<Class<*>, Method>()

    @Suppress("UNCHECKED_CAST")
    public suspend fun <Req : Wirespec.Request<*>, Res : Wirespec.Response<*>> send(request: Req): Res {
        val declaringClass = request::class.java.declaringClass
        val toRequest = toRequestCache.computeIfAbsent(declaringClass) { cls ->
            cls.declaredMethods.first { it.name == "toRawRequest" || it.name == "toRequest" }
        }
        val fromResponse = fromResponseCache.computeIfAbsent(declaringClass) { cls ->
            cls.declaredMethods.first { it.name == "fromRawResponse" || it.name == "fromResponse" }
        }
        val instance = declaringClass.getDeclaredField("INSTANCE").get(null)
        val (contentType, serialization) = serializationResolver.writeRequest()
        val rawRequest = toRequest.invoke(instance, serialization, request) as Wirespec.RawRequest
        val rawResponse = executeRequest(rawRequest, contentType, client)
        return fromResponse.invoke(instance, serializationResolver.readResponse(rawResponse).serialization, rawResponse) as Res
    }

    private suspend fun executeRequest(
        request: Wirespec.RawRequest,
        contentType: String,
        client: WebClient,
    ): Wirespec.RawResponse = client
        .method(HttpMethod.valueOf(request.method))
        .uri { uriBuilder ->
            uriBuilder
                .path(request.path.joinToString("/"))
                .apply { request.queries.filterNotEmpty().forEach { (key, value) -> queryParam(key, value) } }
                .build()
        }
        .headers { headers ->
            request.headers.filterNotEmpty().forEach { (key, value) -> headers.addAll(key, value) }
            if (request.body != null && headers.contentType == null) headers.contentType = MediaType.parseMediaType(contentType)
        }
        .apply { request.body?.let { bodyValue(it) } }
        .exchangeToMono { response ->
            response.bodyToMono<ByteArray>()
                .map { body ->
                    Wirespec.RawResponse(
                        statusCode = response.statusCode().value(),
                        headers = response.headers().asHttpHeaders().toRawHeaders(),
                        body = body,
                    )
                }
                .switchIfEmpty(
                    Mono.just(
                        Wirespec.RawResponse(
                            statusCode = response.statusCode().value(),
                            headers = response.headers().asHttpHeaders().toRawHeaders(),
                            body = null,
                        ),
                    ),
                )
        }
        .onErrorResume { throwable ->
            when (throwable) {
                is WebClientResponseException ->
                    Wirespec.RawResponse(
                        statusCode = throwable.statusCode.value(),
                        headers = throwable.headers.toRawHeaders(),
                        body = throwable.responseBodyAsByteArray,
                    ).let { Mono.just(it) }

                else -> Mono.error(throwable)
            }
        }
        .awaitSingle()

    // Not toMap(): HttpHeaders is a Map in Spring Framework 6, which this is compiled against, but not
    // in Spring Framework 7, so the cast fails at runtime there. HttpHeaders.forEach exists in both.
    private fun HttpHeaders.toRawHeaders(): Map<String, List<String>> = LinkedMultiValueMap<String, String>().also { map ->
        forEach { name, values -> map[name] = values }
    }
}
