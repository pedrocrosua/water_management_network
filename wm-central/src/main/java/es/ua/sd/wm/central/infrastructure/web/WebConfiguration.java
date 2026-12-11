package es.ua.sd.wm.central.infrastructure.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Aplica el control del token interno a todas las rutas de la API interna. */
@Configuration
class WebConfiguration implements WebMvcConfigurer {

    private final InternalTokenInterceptor internalToken;

    WebConfiguration(InternalTokenInterceptor internalToken) {
        this.internalToken = internalToken;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(internalToken).addPathPatterns("/internal/**");
    }
}
