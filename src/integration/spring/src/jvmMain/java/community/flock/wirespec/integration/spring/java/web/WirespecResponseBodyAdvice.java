package community.flock.wirespec.integration.spring.java.web;

import community.flock.wirespec.integration.spring.shared.RawBody;
import community.flock.wirespec.integration.spring.shared.UtilsKt;
import community.flock.wirespec.java.Wirespec;
import community.flock.wirespec.java.serde.ContentSerialization;
import community.flock.wirespec.java.serde.SerializationResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.jetbrains.annotations.NotNull;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@ControllerAdvice
public class WirespecResponseBodyAdvice implements ResponseBodyAdvice<Object> {

    private final SerializationResolver serializationResolver;
    private final Map<Class<?>, Method> toResponseCache = new ConcurrentHashMap<>();

    public WirespecResponseBodyAdvice(SerializationResolver serializationResolver) {
        this.serializationResolver = serializationResolver;
    }

    @Override
    public boolean supports(MethodParameter returnType, @NotNull Class<? extends HttpMessageConverter<?>> converterType) {
        return Wirespec.Response.class.isAssignableFrom(returnType.getParameterType());
    }

    @Override
    public Object beforeBodyWrite(
            Object body,
            @NotNull MethodParameter returnType,
            @NotNull MediaType selectedContentType,
            @NotNull Class<? extends HttpMessageConverter<?>> selectedConverterType,
            @NotNull ServerHttpRequest request,
            @NotNull ServerHttpResponse response
    ) {
        try {
            Class<?> declaringClass = returnType.getParameterType().getDeclaringClass();
            Method toResponse = toResponseCache.computeIfAbsent(
                    declaringClass,
                    cls -> WirespecMethodArgumentResolver.findStaticFactory(cls, "toRawResponse", "toResponse"));

            if (body instanceof Wirespec.Response<?> wirespecResponse) {
                ContentSerialization contentSerialization = serializationResolver.writeResponse(toRawRequest(request));
                Wirespec.RawResponse rawResponse = (Wirespec.RawResponse) toResponse.invoke(null, contentSerialization.serialization(), wirespecResponse);

                response.setStatusCode(HttpStatusCode.valueOf(rawResponse.statusCode()));
                for (Map.Entry<String, List<String>> entry : rawResponse.headers().entrySet()) {
                    response.getHeaders().put(entry.getKey(), entry.getValue());
                }
                return rawResponse.body().map(bytes -> new RawBody(bytes, contentSerialization.contentType())).orElse(null);
            }
            return body;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * The request the response answers, without its body: the argument resolver has read it already.
     */
    private static Wirespec.RawRequest toRawRequest(ServerHttpRequest request) {
        HttpServletRequest servletRequest = ((ServletServerHttpRequest) request).getServletRequest();
        return new Wirespec.RawRequest(
                servletRequest.getMethod(),
                UtilsKt.extractPath(servletRequest),
                UtilsKt.extractQueries(servletRequest),
                UtilsKt.extractHeaders(servletRequest),
                Optional.empty()
        );
    }
}
