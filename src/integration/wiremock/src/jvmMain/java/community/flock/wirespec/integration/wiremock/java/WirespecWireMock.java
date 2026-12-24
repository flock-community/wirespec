package community.flock.wirespec.integration.wiremock.java;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.client.MappingBuilder;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.http.HttpHeader;
import com.github.tomakehurst.wiremock.http.Request;
import com.github.tomakehurst.wiremock.matching.MatchResult;
import com.github.tomakehurst.wiremock.matching.UrlPattern;
import community.flock.wirespec.integration.jackson.v2.java.WirespecSerialization;
import community.flock.wirespec.java.Wirespec;
import community.flock.wirespec.java.serde.ContentSerialization;
import community.flock.wirespec.java.serde.ContentTypeSerializationResolver;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Start building a WireMock stub for a Wirespec endpoint. Mirrors WireMock's own
 * {@code get(urlEqualTo(...))} / {@code post(urlEqualTo(...))} factories — the returned
 * builder accepts only {@link Wirespec.Response} values that belong to the same endpoint:
 *
 * <pre>
 *     import static community.flock.wirespec.integration.wiremock.java.WirespecWireMock.wirespec;
 *
 *     server.stubFor(wirespec(GetTodos.api)
 *             .willReturn(new GetTodos.Response200(todos)));
 * </pre>
 *
 * Passing a response from a different endpoint is a compile error.
 * <p>
 * The endpoint's HTTP method and path template drive the WireMock request matcher
 * (path parameters match any non-slash segment).
 */
public final class WirespecWireMock {

    private static final Pattern PATH_PARAM_PATTERN = Pattern.compile("\\{[^/}]+}");
    private static final Wirespec.Serialization DEFAULT_SERIALIZATION = new WirespecSerialization(new ObjectMapper());

    private WirespecWireMock() {}

    public static <Req extends Wirespec.Request<?>, Res extends Wirespec.Response<?>> WirespecMappingBuilder<Res> wirespec(
            Wirespec.Server<Req, Res> endpoint) {
        return new WirespecMappingBuilder<>(endpoint, requestBuilder(endpoint));
    }

    public static final class WirespecMappingBuilder<Res extends Wirespec.Response<?>> {
        private final Wirespec.Server<?, Res> endpoint;
        private final MappingBuilder mapping;

        WirespecMappingBuilder(Wirespec.Server<?, Res> endpoint, MappingBuilder mapping) {
            this.endpoint = endpoint;
            this.mapping = mapping;
        }

        /**
         * Serialize {@code response} through a Jackson-backed {@link Wirespec.Serialization}
         * and attach it as this stub's response. Returns the underlying {@link MappingBuilder}
         * so callers can keep chaining WireMock methods (e.g. {@code .atPriority(...)},
         * {@code .inScenario(...)}).
         */
        public MappingBuilder willReturn(Res response) {
            return willReturn(response, DEFAULT_SERIALIZATION);
        }

        /**
         * Serialize {@code response} through {@code serialization} and attach it as this stub's response.
         * Pass your own {@link Wirespec.Serialization} to customize the ObjectMapper or swap in a
         * different serializer.
         */
        public MappingBuilder willReturn(Res response, Wirespec.Serialization serialization) {
            return mapping.willReturn(responseBuilder(endpoint.getServer(serialization).to(response)));
        }

        /**
         * A stub per serialization of {@code resolver}, each for the requests that accept its content type, with
         * {@code response} written in that type and with its {@code Content-Type}, unless the response declares one:
         *
         * <pre>
         *     wirespec(GetTodos.api).willReturnPerContentType(new GetTodos.Response200(todos), resolver).forEach(server::stubFor);
         * </pre>
         *
         * WireMock fixes the response of a stub when it is registered, so a stub cannot choose the serialization by
         * the request it answers: one stub per content type can. They match a request with {@code resolver} itself, a
         * matcher that only runs in the same JVM as the WireMock server.
         */
        public List<MappingBuilder> willReturnPerContentType(Res response, ContentTypeSerializationResolver resolver) {
            return resolver.serializations().stream()
                    .map(contentSerialization -> requestBuilder(endpoint)
                            .andMatching(request -> MatchResult.of(resolver.writeResponse(toRawRequest(request)).equals(contentSerialization)))
                            .willReturn(contentTypedResponseBuilder(endpoint.getServer(contentSerialization.serialization()).to(response), contentSerialization)))
                    .toList();
        }
    }

    private static ResponseDefinitionBuilder contentTypedResponseBuilder(Wirespec.RawResponse rawResponse, ContentSerialization contentSerialization) {
        ResponseDefinitionBuilder builder = responseBuilder(rawResponse);
        if (rawResponse.body().isPresent() && !declaresContentType(rawResponse)) {
            builder.withHeader("Content-Type", contentSerialization.contentType());
        }
        return builder;
    }

    private static boolean declaresContentType(Wirespec.RawResponse rawResponse) {
        return rawResponse.headers().entrySet().stream()
                .anyMatch(header -> header.getKey().equalsIgnoreCase("Content-Type") && !header.getValue().isEmpty());
    }

    static Wirespec.RawRequest toRawRequest(Request request) {
        URI uri = URI.create(request.getAbsoluteUrl());
        List<String> segments = Arrays.stream(uri.getRawPath().split("/"))
                .filter(segment -> !segment.isEmpty())
                .map(WirespecWireMock::decode)
                .toList();
        Map<String, List<String>> queries = Optional.ofNullable(uri.getRawQuery()).stream()
                .flatMap(query -> Arrays.stream(query.split("&")))
                .filter(param -> !param.isEmpty())
                .map(param -> param.split("=", 2))
                .collect(Collectors.groupingBy(
                        param -> decode(param[0]),
                        Collectors.mapping(param -> param.length > 1 ? decode(param[1]) : "", Collectors.toList())));
        Map<String, List<String>> headers = request.getHeaders().all().stream()
                .collect(Collectors.toMap(HttpHeader::key, HttpHeader::values, (first, second) -> first));
        return new Wirespec.RawRequest(
                request.getMethod().value(),
                segments,
                queries,
                headers,
                Optional.ofNullable(request.getBody()).filter(body -> body.length > 0));
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }

    private static MappingBuilder requestBuilder(Wirespec.Server<?, ?> endpoint) {
        UrlPattern urlPattern = urlPatternFor(endpoint.getPathTemplate());
        return switch (endpoint.getMethod().toUpperCase()) {
            case "GET" -> WireMock.get(urlPattern);
            case "PUT" -> WireMock.put(urlPattern);
            case "POST" -> WireMock.post(urlPattern);
            case "DELETE" -> WireMock.delete(urlPattern);
            case "PATCH" -> WireMock.patch(urlPattern);
            case "HEAD" -> WireMock.head(urlPattern);
            case "OPTIONS" -> WireMock.options(urlPattern);
            case "TRACE" -> WireMock.trace(urlPattern);
            default -> WireMock.any(urlPattern);
        };
    }

    private static ResponseDefinitionBuilder responseBuilder(Wirespec.RawResponse rawResponse) {
        ResponseDefinitionBuilder builder = WireMock.aResponse().withStatus(rawResponse.statusCode());
        for (Map.Entry<String, java.util.List<String>> entry : rawResponse.headers().entrySet()) {
            for (String value : entry.getValue()) {
                builder.withHeader(entry.getKey(), value);
            }
        }
        rawResponse.body().ifPresent(builder::withBody);
        return builder;
    }

    static UrlPattern urlPatternFor(String pathTemplate) {
        if (!PATH_PARAM_PATTERN.matcher(pathTemplate).find()) {
            return WireMock.urlPathEqualTo(pathTemplate);
        }
        String[] parts = PATH_PARAM_PATTERN.split(pathTemplate, -1);
        StringBuilder regex = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            regex.append(Pattern.quote(parts[i]));
            if (i < parts.length - 1) {
                regex.append("[^/]+");
            }
        }
        return WireMock.urlPathMatching(regex.toString());
    }
}
