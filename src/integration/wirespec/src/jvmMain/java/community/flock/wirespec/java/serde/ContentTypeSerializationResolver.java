package community.flock.wirespec.java.serde;

import community.flock.wirespec.java.Wirespec;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Resolves by the {@code Content-Type} and {@code Accept} headers, among its serializations. The first is the default:
 * a client writes with it, and it reads and writes every message whose headers name no content type of the others.
 */
public final class ContentTypeSerializationResolver implements SerializationResolver {

    private static final String CONTENT_TYPE = "Content-Type";
    private static final String ACCEPT = "Accept";

    private final List<ContentSerialization> serializations;

    public ContentTypeSerializationResolver(ContentSerialization defaultSerialization, ContentSerialization... others) {
        this.serializations = Stream.concat(Stream.of(defaultSerialization), Arrays.stream(others)).toList();
    }

    public List<ContentSerialization> serializations() {
        return serializations;
    }

    @Override
    public ContentSerialization writeRequest() {
        return serializations.get(0);
    }

    @Override
    public ContentSerialization readRequest(Wirespec.RawRequest request) {
        return contentSerialization(request.headers());
    }

    @Override
    public ContentSerialization writeResponse(Wirespec.RawRequest request) {
        List<String> values = values(request.headers(), ACCEPT).stream()
                .flatMap(it -> Arrays.stream(it.split(",")))
                .filter(it -> !it.isBlank())
                .toList();
        List<MediaRange> ranges = IntStream.range(0, values.size())
                .mapToObj(position -> MediaRange.parse(values.get(position), position))
                .toList();
        return serializations.stream()
                .flatMap(serialization -> rangeOf(ranges, serialization).stream().map(range -> new Accepted(serialization, range)))
                .filter(accepted -> accepted.range().quality() > 0)
                .min(Comparator.comparingDouble((Accepted accepted) -> -accepted.range().quality())
                        .thenComparingInt(accepted -> accepted.range().position()))
                .map(Accepted::serialization)
                .orElseGet(this::writeRequest);
    }

    @Override
    public ContentSerialization readResponse(Wirespec.RawResponse response) {
        return contentSerialization(response.headers());
    }

    private ContentSerialization contentSerialization(Map<String, List<String>> headers) {
        return values(headers, CONTENT_TYPE).stream()
                .findFirst()
                .map(ContentTypeSerializationResolver::mediaType)
                .flatMap(type -> serializations.stream().filter(it -> mediaType(it.contentType()).equals(type)).findFirst())
                .orElseGet(this::writeRequest);
    }

    /**
     * The range that sets the quality of the serialization: the most specific one that matches it, so
     * {@code application/xml;q=0} refuses XML even when the header also accepts every type (RFC 9110, section 12.5.1).
     */
    private static Optional<MediaRange> rangeOf(List<MediaRange> ranges, ContentSerialization serialization) {
        String mediaType = mediaType(serialization.contentType());
        return ranges.stream()
                .filter(range -> range.matches(mediaType))
                .max(Comparator.comparingInt(MediaRange::specificity));
    }

    /**
     * The media type without its parameters, such as {@code application/json} for {@code application/json; charset=utf-8}.
     */
    private static String mediaType(String contentType) {
        return contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Header names are case-insensitive (RFC 9110).
     */
    private static List<String> values(Map<String, List<String>> headers, String name) {
        return headers.entrySet().stream()
                .filter(entry -> entry.getKey().equalsIgnoreCase(name))
                .flatMap(entry -> entry.getValue().stream())
                .toList();
    }

    private record Accepted(ContentSerialization serialization, MediaRange range) {
    }

    /**
     * A media range of an {@code Accept} header, such as {@code text/html;q=0.8}, and where the header lists it.
     */
    private record MediaRange(String type, double quality, int position) {

        static MediaRange parse(String value, int position) {
            List<String> parts = Arrays.stream(value.split(";")).map(String::trim).toList();
            double quality = parts.stream()
                    .skip(1)
                    .filter(it -> it.startsWith("q="))
                    .findFirst()
                    .flatMap(it -> parseQuality(it.substring(2)))
                    .orElse(1.0);
            return new MediaRange(parts.get(0).toLowerCase(Locale.ROOT), quality, position);
        }

        private static Optional<Double> parseQuality(String value) {
            try {
                return Optional.of(Double.parseDouble(value));
            } catch (NumberFormatException e) {
                return Optional.empty();
            }
        }

        int specificity() {
            if (type.equals("*/*")) return 0;
            if (type.endsWith("/*")) return 1;
            return 2;
        }

        boolean matches(String mediaType) {
            return type.equals("*/*")
                    || type.equals(mediaType)
                    || (type.endsWith("/*") && mediaType.startsWith(type.substring(0, type.length() - 1)));
        }
    }
}
