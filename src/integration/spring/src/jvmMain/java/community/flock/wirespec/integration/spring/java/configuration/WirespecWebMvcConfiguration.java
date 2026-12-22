package community.flock.wirespec.integration.spring.java.configuration;

import community.flock.wirespec.integration.spring.java.web.WirespecMethodArgumentResolver;
import community.flock.wirespec.integration.spring.shared.RawBodyHttpMessageConverter;
import community.flock.wirespec.integration.spring.shared.WirespecJsonMapper;
import community.flock.wirespec.java.Wirespec;
import community.flock.wirespec.java.serde.SerializationResolver;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

@Configuration
public class WirespecWebMvcConfiguration implements WebMvcConfigurer {

    private final SerializationResolver serializationResolver;
    private final WirespecJsonMapper wirespecJsonMapper;

    public WirespecWebMvcConfiguration(SerializationResolver serializationResolver, WirespecJsonMapper wirespecJsonMapper) {
        this.serializationResolver = serializationResolver;
        this.wirespecJsonMapper = wirespecJsonMapper;
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> argumentResolvers) {
        argumentResolvers.add(new WirespecMethodArgumentResolver(serializationResolver, wirespecJsonMapper));
    }

    /**
     * First, so that it writes a Wirespec response before Jackson can claim it.
     */
    @Override
    public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        converters.add(0, new RawBodyHttpMessageConverter(Wirespec.Response.class));
    }
}
