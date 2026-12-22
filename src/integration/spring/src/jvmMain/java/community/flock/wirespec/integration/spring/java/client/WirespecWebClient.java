package community.flock.wirespec.integration.spring.java.client;

import community.flock.wirespec.java.Wirespec;
import community.flock.wirespec.java.Wirespec.Serialization;
import community.flock.wirespec.java.serde.ContentSerialization;
import community.flock.wirespec.java.serde.ContentTypeSerializationResolver;
import community.flock.wirespec.java.serde.SerializationResolver;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public class WirespecWebClient {
    private final WebClient client;
    private final SerializationResolver serializationResolver;
    private final Map<Class<?>, Method> toRequestCache = new ConcurrentHashMap<>();
    private final Map<Class<?>, Method> fromResponseCache = new ConcurrentHashMap<>();

    public WirespecWebClient(WebClient client, SerializationResolver serializationResolver) {
        this.client = client;
        this.serializationResolver = serializationResolver;
    }

    /**
     * Reads and writes every body with the serialization, as JSON.
     */
    public WirespecWebClient(WebClient client, Serialization wirespecSerde) {
        this(client, new ContentTypeSerializationResolver(new ContentSerialization(MediaType.APPLICATION_JSON_VALUE, wirespecSerde)));
    }

    @SuppressWarnings("unchecked")
    public <Req extends Wirespec.Request<?>, Res extends Wirespec.Response<?>> CompletableFuture<Res> send(Req request) {
        try {
            Class<?> declaringClass = request.getClass().getDeclaringClass();
            // The IR emitter declares the raw-mapping statics on the endpoint class itself;
            // the Handler interface is searched as well for emitters that nest them there.
            Method toRequest = toRequestCache.computeIfAbsent(declaringClass, cls ->
                    findStaticMethod(cls, "toRawRequest", "toRequest"));
            Method fromResponse = fromResponseCache.computeIfAbsent(declaringClass, cls ->
                    findStaticMethod(cls, "fromRawResponse", "fromResponse"));

            ContentSerialization contentSerialization = serializationResolver.writeRequest();
            Wirespec.RawRequest rawRequest = (Wirespec.RawRequest) toRequest.invoke(null, contentSerialization.serialization(), request);
            return executeRequest(rawRequest, contentSerialization.contentType(), client)
                    .thenApply(rawResponse -> {
                        try {
                            return (Res) fromResponse.invoke(null, serializationResolver.readResponse(rawResponse).serialization(), rawResponse);
                        } catch (Exception ex) {
                            throw new RuntimeException(ex);
                        }
                    });

        } catch (Exception e) {
            CompletableFuture<Res> future = new CompletableFuture<>();
            future.completeExceptionally(e);
            return future;
        }
    }

    private static Method findStaticMethod(Class<?> endpointClass, String... names) {
        List<String> nameList = Arrays.asList(names);
        return Arrays.stream(endpointClass.getDeclaredClasses())
                .filter(c -> c.getSimpleName().equals("Handler"))
                .findFirst()
                .stream()
                .flatMap(handler -> Arrays.stream(handler.getDeclaredMethods()))
                .filter(m -> nameList.contains(m.getName()) && Modifier.isStatic(m.getModifiers()))
                .findFirst()
                .orElseGet(() -> Arrays.stream(endpointClass.getDeclaredMethods())
                        .filter(m -> nameList.contains(m.getName()) && Modifier.isStatic(m.getModifiers()))
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException(names[0] + " method not found in " + endpointClass)));
    }

    private CompletableFuture<Wirespec.RawResponse> executeRequest(Wirespec.RawRequest request, String contentType, WebClient client) {
        WebClient.RequestBodySpec spec = client.method(HttpMethod.valueOf(request.method()))
                .uri(uriBuilder -> {
                    uriBuilder.path(String.join("/", request.path()));
                    request.queries().forEach((key, value) -> {
                        if (value != null && !value.isEmpty()) {
                            uriBuilder.queryParam(key, value);
                        }
                    });
                    return uriBuilder.build();
                })
                .headers(headers -> {
                    request.headers().forEach((key, value) -> {
                        if (value != null && !value.isEmpty()) {
                            headers.addAll(key, value);
                        }
                    });
                    if (request.body().isPresent() && headers.getContentType() == null) {
                        headers.setContentType(MediaType.parseMediaType(contentType));
                    }
                });

        request.body().ifPresent(spec::bodyValue);

        return spec.exchangeToMono(response ->
                        response.bodyToMono(byte[].class)
                                .map(body -> new Wirespec.RawResponse(
                                        response.statusCode().value(),
                                        toRawHeaders(response.headers().asHttpHeaders()),
                                        Optional.of(body)
                                ))
                                .defaultIfEmpty(new Wirespec.RawResponse(
                                        response.statusCode().value(),
                                        toRawHeaders(response.headers().asHttpHeaders()),
                                        Optional.empty()
                                ))
                )
                .onErrorResume(throwable -> {
                    if (throwable instanceof WebClientResponseException e) {
                        return Mono.just(new Wirespec.RawResponse(
                                e.getStatusCode().value(),
                                toRawHeaders(e.getHeaders()),
                                Optional.of(e.getResponseBodyAsByteArray())
                        ));
                    } else {
                        return Mono.error(throwable);
                    }
                })
                .toFuture();
    }

    /**
     * Converts Spring {@link HttpHeaders} into the {@link Map} expected by
     * {@link Wirespec.RawResponse}.
     *
     * <p>This deliberately avoids casting {@link HttpHeaders} to {@link Map}: in Spring Framework 6
     * {@code HttpHeaders} implements {@code MultiValueMap} (and therefore {@code Map}), but in Spring
     * Framework 7 it no longer does. Iterating via {@link HttpHeaders#forEach} works on both versions,
     * so a jar compiled against Spring 6 keeps working at runtime on Spring 7.
     */
    private static Map<String, List<String>> toRawHeaders(HttpHeaders headers) {
        final var map = new LinkedMultiValueMap<String, String>();
        headers.forEach(map::put);
        return map;
    }
}
