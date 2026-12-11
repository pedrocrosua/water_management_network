package es.ua.sd.wm.front;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Le dice a la página dónde está API_Central: /config.js define window.API_CENTRAL_URL con la
 * dirección configurada. Así la misma página sirve en local y en Railway.
 */
@RestController
class ConfigController {

    private final String script;

    ConfigController(@Value("${api-central.url}") String apiCentralUrl) {
        // Solo una URL http(s) sencilla: el valor se escribe dentro de un script de la página.
        if (!apiCentralUrl.matches("https?://[A-Za-z0-9.:/_-]+")) {
            throw new IllegalArgumentException("api-central.url must be an http(s) URL: " + apiCentralUrl);
        }
        String url = apiCentralUrl.endsWith("/") ? apiCentralUrl.substring(0, apiCentralUrl.length() - 1)
                : apiCentralUrl;
        this.script = "window.API_CENTRAL_URL = \"" + url + "\";\n";
    }

    @GetMapping(value = "/config.js", produces = "text/javascript")
    String config() {
        return script;
    }
}
