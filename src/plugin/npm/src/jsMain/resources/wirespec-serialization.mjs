const encoder = new TextEncoder();
const decoder = new TextDecoder();

export const wirespecSerialization = {
    deserialize(raw) {
        if (raw === undefined) {
            return undefined;
        }
        if (raw.startsWith('{') && raw.endsWith('}')) return JSON.parse(raw);
        if (raw.startsWith('[') && raw.endsWith(']')) return JSON.parse(raw);
        return raw;
    },
    serialize(type) {
        if (typeof type === 'string') {
            return type;
        }

        return JSON.stringify(type);
    },
    serializeBody(t, _type) {
        return encoder.encode(JSON.stringify(t));
    },
    deserializeBody(raw, _type) {
        return JSON.parse(decoder.decode(raw));
    },
    serializePath(t, _type) {
        return String(t);
    },
    deserializePath(raw, _type) {
        return raw;
    },
    serializeParam(value, _type) {
        return Array.isArray(value) ? value.map(String) : [String(value)];
    },
    deserializeParam(values, _type) {
        return values[0];
    },
};

// Header names are case-insensitive (RFC 9110); a value is a list in the IR shapes and a string in the legacy ones.
const headerValues = (headers, name) =>
    Object.entries(headers ?? {})
        .filter(([key]) => key.toLowerCase() === name.toLowerCase())
        .flatMap(([, value]) => (Array.isArray(value) ? value : [value]))
        .filter((value) => value !== undefined && value !== null)
        .map(String);

// The media type without its parameters, such as `application/json` for `application/json; charset=utf-8`.
const mediaType = (contentType) => contentType.split(';')[0].trim().toLowerCase();

const toMediaRange = (value, position) => {
    const [type, ...parameters] = value.split(';').map((part) => part.trim());
    const q = parameters.find((parameter) => parameter.startsWith('q='));
    const quality = q === undefined ? 1 : Number(q.slice(2));
    return { type: type.toLowerCase(), quality: Number.isNaN(quality) ? 1 : quality, position };
};

const specificity = (range) => (range.type === '*/*' ? 0 : range.type.endsWith('/*') ? 1 : 2);

const matches = (range, type) =>
    range.type === '*/*' || range.type === type || (range.type.endsWith('/*') && type.startsWith(range.type.slice(0, -1)));

// The range that sets the quality of a content type: the most specific one that matches it, so
// `application/xml;q=0` refuses XML even when the header also accepts every type (RFC 9110, section 12.5.1).
const rangeOf = (ranges, contentType) =>
    ranges
        .filter((range) => matches(range, mediaType(contentType)))
        .reduce((best, range) => (best === undefined || specificity(range) > specificity(best) ? range : best), undefined);

/**
 * Resolves by the `Content-Type` and `Accept` headers, among the given serializations. The first is the default: a
 * client writes with it, and it reads and writes every message whose headers name no content type of the others.
 */
export function contentTypeSerializationResolver(defaultSerialization, ...others) {
    const serializations = [defaultSerialization, ...others];
    const byContentType = (headers) => {
        const [contentType] = headerValues(headers, 'Content-Type');
        return (contentType && serializations.find((it) => mediaType(it.contentType) === mediaType(contentType))) ?? serializations[0];
    };
    return {
        serializations,
        writeRequest: () => serializations[0],
        readRequest: (request) => byContentType(request.headers),
        writeResponse: (request) => {
            const ranges = headerValues(request.headers, 'Accept')
                .flatMap((value) => value.split(','))
                .filter((value) => value.trim().length > 0)
                .map(toMediaRange);
            const [best] = serializations
                .map((serialization) => ({ serialization, range: rangeOf(ranges, serialization.contentType) }))
                .filter(({ range }) => range !== undefined && range.quality > 0)
                .sort((a, b) => b.range.quality - a.range.quality || a.range.position - b.range.position);
            return best?.serialization ?? serializations[0];
        },
        readResponse: (response) => byContentType(response.headers),
    };
}

export const wirespecSerializationResolver = contentTypeSerializationResolver({
    contentType: 'application/json',
    serialization: wirespecSerialization,
});
