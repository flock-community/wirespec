package community.flock.wirespec.integration.spring.kotlin.web

import community.flock.wirespec.integration.spring.shared.RawBody
import community.flock.wirespec.integration.spring.shared.extractHeaders
import community.flock.wirespec.integration.spring.shared.extractPath
import community.flock.wirespec.integration.spring.shared.extractQueries
import community.flock.wirespec.kotlin.Wirespec
import community.flock.wirespec.kotlin.serde.SerializationResolver
import org.springframework.core.MethodParameter
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.converter.HttpMessageConverter
import org.springframework.http.server.ServerHttpRequest
import org.springframework.http.server.ServerHttpResponse
import org.springframework.http.server.ServletServerHttpRequest
import org.springframework.web.bind.annotation.ControllerAdvice
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

@ControllerAdvice
public class WirespecResponseBodyAdvice(
    private val serializationResolver: SerializationResolver,
) : ResponseBodyAdvice<Any?> {

    private val toResponseCache = ConcurrentHashMap<Class<*>, Method>()

    override fun supports(returnType: MethodParameter, converterType: Class<out HttpMessageConverter<*>?>): Boolean = Wirespec.Response::class.java.isAssignableFrom(returnType.parameterType)

    override fun beforeBodyWrite(
        body: Any?,
        returnType: MethodParameter,
        selectedContentType: MediaType,
        selectedConverterType: Class<out HttpMessageConverter<*>>,
        request: ServerHttpRequest,
        response: ServerHttpResponse,
    ): Any? {
        val declaringClass = returnType.parameterType.declaringClass
        val toResponse = toResponseCache.computeIfAbsent(declaringClass) { cls ->
            cls.declaredMethods.first { it.name == "toRawResponse" || it.name == "toResponse" }
        }
        val instance = declaringClass.getDeclaredField("INSTANCE").get(null)
        return when (body) {
            is Wirespec.Response<*> -> {
                val (contentType, serialization) = serializationResolver.writeResponse(request.toRawRequest())
                val rawResponse = toResponse.invoke(instance, serialization, body) as Wirespec.RawResponse
                response.setStatusCode(HttpStatusCode.valueOf(rawResponse.statusCode))
                response.headers.putAll(rawResponse.headers)
                rawResponse.body?.let { RawBody(it, contentType) }
            }
            else -> body
        }
    }

    /** The request the response answers, without its body: the argument resolver has read it already. */
    private fun ServerHttpRequest.toRawRequest(): Wirespec.RawRequest = (this as ServletServerHttpRequest).servletRequest.let {
        Wirespec.RawRequest(
            method = it.method,
            path = it.extractPath(),
            queries = it.extractQueries(),
            headers = it.extractHeaders(),
            body = null,
        )
    }
}
