package community.flock.wirespec.java.serde;

import community.flock.wirespec.java.Wirespec;
import org.junit.Test;

import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.assertEquals;

public class ContentTypeSerializationResolverTest {

    private final ContentSerialization json = new ContentSerialization("application/json", new NamedSerialization("json"));
    private final ContentSerialization xml = new ContentSerialization("application/xml", new NamedSerialization("xml"));
    private final ContentSerialization text = new ContentSerialization("text/plain", new NamedSerialization("text"));

    private final ContentTypeSerializationResolver resolver = new ContentTypeSerializationResolver(json, xml, text);

    @Test
    public void aClientWritesItsRequestsWithTheFirstSerialization() {
        assertEquals(json, resolver.writeRequest());
    }

    @Test
    public void aRequestIsReadByItsContentTypeWithoutParametersAndCase() {
        assertEquals(xml, resolver.readRequest(request(Map.of("Content-Type", List.of("application/xml")))));
        assertEquals(text, resolver.readRequest(request(Map.of("content-type", List.of("Text/Plain; charset=utf-8")))));
    }

    @Test
    public void aRequestWithoutOrWithAnUnknownContentTypeIsReadWithTheFirstSerialization() {
        assertEquals(json, resolver.readRequest(request(Map.of())));
        assertEquals(json, resolver.readRequest(request(Map.of("Content-Type", List.of("application/octet-stream")))));
    }

    @Test
    public void aResponseIsReadByItsContentType() {
        assertEquals(xml, resolver.readResponse(new Wirespec.RawResponse(200, Map.of("Content-Type", List.of("application/xml")), Optional.empty())));
        assertEquals(json, resolver.readResponse(new Wirespec.RawResponse(200, Map.of(), Optional.empty())));
    }

    @Test
    public void aResponseIsWrittenInTheTypeTheRequestAccepts() {
        assertEquals(xml, resolver.writeResponse(request(Map.of("Accept", List.of("application/xml")))));
        assertEquals(text, resolver.writeResponse(request(Map.of("accept", List.of("text/*")))));
        assertEquals(json, resolver.writeResponse(request(Map.of())));
        assertEquals(json, resolver.writeResponse(request(Map.of("Accept", List.of("*/*")))));
        assertEquals(json, resolver.writeResponse(request(Map.of("Accept", List.of("image/png")))));
    }

    @Test
    public void theQualityDecidesAndThenTheOrderOfTheHeader() {
        assertEquals(text, resolver.writeResponse(request(Map.of("Accept", List.of("application/xml;q=0.5, text/plain")))));
        assertEquals(xml, resolver.writeResponse(request(Map.of("Accept", List.of("application/xml, text/plain")))));
        assertEquals(text, resolver.writeResponse(request(Map.of("Accept", List.of("application/xml;q=0.5", "text/plain;q=0.9")))));
    }

    @Test
    public void theMostSpecificMediaRangeSetsTheQuality() {
        assertEquals(xml, resolver.writeResponse(request(Map.of("Accept", List.of("application/json;q=0, */*")))));
        assertEquals(json, resolver.writeResponse(request(Map.of("Accept", List.of("application/*;q=0.1, application/json;q=0.2")))));
    }

    private static Wirespec.RawRequest request(Map<String, List<String>> headers) {
        return new Wirespec.RawRequest("GET", List.of(), Map.of(), headers, Optional.empty());
    }

    private record NamedSerialization(String name) implements Wirespec.Serialization {
        @Override public <T> byte[] serializeBody(T t, Type type) { throw new IllegalStateException(name); }
        @Override public <T> T deserializeBody(byte[] raw, Type type) { throw new IllegalStateException(name); }
        @Override public <T> String serializePath(T t, Type type) { throw new IllegalStateException(name); }
        @Override public <T> T deserializePath(String raw, Type type) { throw new IllegalStateException(name); }
        @Override public <T> List<String> serializeParam(T value, Type type) { throw new IllegalStateException(name); }
        @Override public <T> T deserializeParam(List<String> values, Type type) { throw new IllegalStateException(name); }
    }
}
