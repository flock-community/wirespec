export type Type = string

export interface Serialization {
    serialize<T>(typed: T): string;
    deserialize<T>(raw: string | undefined): T;
    serializeBody<T>(t: T, type: Type): Uint8Array;
    deserializeBody<T>(raw: Uint8Array, type: Type): T;
    serializePath<T>(t: T, type: Type): string;
    deserializePath<T>(raw: string, type: Type): T;
    serializeParam<T>(value: T, type: Type): string[];
    deserializeParam<T>(values: string[], type: Type): T;
}

export declare const wirespecSerialization: Serialization

/** The headers of a raw request or response: a list of values in the IR shapes, a single value in the legacy ones. */
export type RawHeaders = Record<string, string[] | string | undefined>

/** A serialization and the content type it reads and writes, such as `application/json`. */
export type ContentSerialization = {
    contentType: string
    serialization: Serialization
}

/**
 * Chooses the serialization of a message from the raw message, so one API can serve several content types. The
 * generated code takes the serialization it is given: an integration asks the resolver which one to give it.
 */
export interface SerializationResolver {
    /** The serialization a client writes its requests with: no raw request exists before they are written. */
    writeRequest(): ContentSerialization
    /** The serialization a server reads the request with, such as by its `Content-Type`. */
    readRequest(request: { headers: RawHeaders }): ContentSerialization
    /** The serialization a server writes its response to the request with, such as by its `Accept`. */
    writeResponse(request: { headers: RawHeaders }): ContentSerialization
    /** The serialization a client reads the response with, such as by its `Content-Type`. */
    readResponse(response: { headers: RawHeaders }): ContentSerialization
}

/**
 * Resolves by the `Content-Type` and `Accept` headers, among the given serializations. The first is the default: a
 * client writes with it, and it reads and writes every message whose headers name no content type of the others.
 */
export declare function contentTypeSerializationResolver(
    defaultSerialization: ContentSerialization,
    ...others: ContentSerialization[]
): SerializationResolver & { serializations: ContentSerialization[] }

/** Reads and writes every message as JSON, with `wirespecSerialization`. */
export declare const wirespecSerializationResolver: SerializationResolver
