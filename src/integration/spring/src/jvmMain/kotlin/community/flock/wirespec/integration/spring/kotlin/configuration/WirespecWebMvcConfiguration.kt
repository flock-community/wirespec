package community.flock.wirespec.integration.spring.kotlin.configuration

import community.flock.wirespec.integration.spring.kotlin.web.WirespecMethodArgumentResolver
import community.flock.wirespec.integration.spring.shared.RawBodyHttpMessageConverter
import community.flock.wirespec.integration.spring.shared.WirespecJsonMapper
import community.flock.wirespec.kotlin.Wirespec
import community.flock.wirespec.kotlin.serde.SerializationResolver
import org.springframework.context.annotation.Configuration
import org.springframework.http.converter.HttpMessageConverter
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

@Configuration
public open class WirespecWebMvcConfiguration(
    private val serializationResolver: SerializationResolver,
    private val wirespecJsonMapper: WirespecJsonMapper,
) : WebMvcConfigurer {
    override fun addArgumentResolvers(argumentResolvers: MutableList<HandlerMethodArgumentResolver>) {
        argumentResolvers.add(WirespecMethodArgumentResolver(serializationResolver, wirespecJsonMapper))
    }

    /** First, so that it writes a Wirespec response before Jackson can claim it. */
    override fun extendMessageConverters(converters: MutableList<HttpMessageConverter<*>>) {
        converters.add(0, RawBodyHttpMessageConverter(Wirespec.Response::class.java))
    }
}
