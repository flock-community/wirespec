package community.flock.wirespec.integration.spring.shared

import org.springframework.http.HttpInputMessage
import org.springframework.http.HttpOutputMessage
import org.springframework.http.MediaType
import org.springframework.http.converter.HttpMessageConverter
import org.springframework.http.converter.HttpMessageNotReadableException

/**
 * Writes a [RawBody] as it is, with its content type unless the response declares one.
 *
 * Spring picks a converter by the class of the value a controller returns and the `Accept` header of the request,
 * before the response body advice turns a Wirespec response into a [RawBody]. So this converter accepts a
 * [responseType] for every media type: otherwise Spring answers 406 to a request that accepts only a content type
 * Jackson cannot write, before the advice had the chance to pick a serialization that can.
 */
public class RawBodyHttpMessageConverter(
    private val responseType: Class<*>,
) : HttpMessageConverter<Any> {

    override fun canRead(clazz: Class<*>, mediaType: MediaType?): Boolean = false

    override fun canWrite(clazz: Class<*>, mediaType: MediaType?): Boolean = responseType.isAssignableFrom(clazz) || RawBody::class.java.isAssignableFrom(clazz)

    override fun getSupportedMediaTypes(): List<MediaType> = listOf(MediaType.ALL)

    override fun read(clazz: Class<out Any>, inputMessage: HttpInputMessage): Any = throw HttpMessageNotReadableException("A Wirespec request is read by its argument resolver", inputMessage)

    override fun write(t: Any, contentType: MediaType?, outputMessage: HttpOutputMessage) {
        val body = t as? RawBody ?: error("The response body advice turns every Wirespec response into a RawBody, not into ${t::class.java.name}")
        outputMessage.headers.apply { if (getContentType() == null) setContentType(MediaType.parseMediaType(body.contentType)) }
        outputMessage.body.write(body.bytes)
    }
}
