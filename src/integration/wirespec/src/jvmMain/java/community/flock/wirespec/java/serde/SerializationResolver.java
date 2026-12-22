package community.flock.wirespec.java.serde;

import community.flock.wirespec.java.Wirespec;

/**
 * Chooses the serialization of a message from the raw message, so one API can serve several content types. The
 * generated code takes the serialization it is given: an integration asks the resolver which one to give it.
 */
public interface SerializationResolver {

    /**
     * The serialization a client writes its requests with: no raw request exists before they are written.
     */
    ContentSerialization writeRequest();

    /**
     * The serialization a server reads the request with, such as by its {@code Content-Type}.
     */
    ContentSerialization readRequest(Wirespec.RawRequest request);

    /**
     * The serialization a server writes its response to the request with, such as by its {@code Accept}.
     */
    ContentSerialization writeResponse(Wirespec.RawRequest request);

    /**
     * The serialization a client reads the response with, such as by its {@code Content-Type}.
     */
    ContentSerialization readResponse(Wirespec.RawResponse response);
}
