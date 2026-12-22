package community.flock.wirespec.java.serde;

import community.flock.wirespec.java.Wirespec;

/**
 * A serialization and the content type it reads and writes, such as {@code application/json}.
 */
public record ContentSerialization(String contentType, Wirespec.Serialization serialization) {
}
