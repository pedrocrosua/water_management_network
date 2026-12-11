package es.ua.sd.wm.apicentral.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * El Front es otra web (otra dirección), así que el navegador solo deja leer las respuestas de
 * API_Central si esta lo permite (CORS). Se permite solo GET: desde un navegador nadie puede
 * enviar lecturas ni alertas.
 */
@Configuration
class CorsConfiguration implements WebMvcConfigurer {

    private final String frontUrl;

    CorsConfiguration(@Value("${front.url}") String frontUrl) {
        this.frontUrl = frontUrl;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**").allowedOrigins(frontUrl).allowedMethods("GET");
    }
}
