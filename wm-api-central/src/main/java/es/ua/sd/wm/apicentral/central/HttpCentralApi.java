package es.ua.sd.wm.apicentral.central;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * Habla con la API interna de WM_Central por HTTP. En Railway va por la red privada
 * (wm-central.railway.internal), que no sale a Internet. Cada llamada lleva el token interno.
 */
@Component
class HttpCentralApi implements CentralApi {

    private final RestClient rest;

    HttpCentralApi(@Value("${central.url}") String centralUrl, @Value("${internal.token}") String internalToken) {
        // Tiempos cortos: si WM_Central no está, el Front lo sabe enseguida (consulta cada 2 s).
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(3));
        this.rest = RestClient.builder()
                .baseUrl(centralUrl)
                .requestFactory(requestFactory)
                .defaultHeader("X-Internal-Token", internalToken)
                .build();
    }

    @Override
    public ResponseEntity<String> get(String path) {
        return send(rest.get().uri(path));
    }

    @Override
    public ResponseEntity<String> put(String path, String json, String clientIp) {
        return send(rest.put()
                .uri(path)
                .header("X-Client-Ip", clientIp)
                .contentType(MediaType.APPLICATION_JSON)
                .body(json));
    }

    @Override
    public ResponseEntity<String> delete(String path, String clientIp) {
        return send(rest.delete()
                .uri(path)
                .header("X-Client-Ip", clientIp));
    }

    /** Envía la petición y devuelve el código, el tipo y el cuerpo de la respuesta (sin el resto de cabeceras). */
    private static ResponseEntity<String> send(RestClient.RequestHeadersSpec<?> request) {
        ResponseEntity<String> answer;
        try {
            answer = request.retrieve()
                    .onStatus(status -> true, (sent, response) -> { }) // un 4xx no es una excepción: se reenvía
                    .toEntity(String.class);
        } catch (ResourceAccessException unreachable) {
            throw new CentralUnavailableException("WM_Central does not answer: " + unreachable.getMessage());
        }
        if (answer.getStatusCode().value() == 401) {
            // El fallo es de configuración de API_Central, no del cliente: no se le devuelve un 401.
            throw new CentralUnavailableException("WM_Central rejected the internal token: check INTERNAL_TOKEN");
        }
        if (answer.getStatusCode().is5xxServerError()) {
            throw new CentralUnavailableException("WM_Central answered " + answer.getStatusCode().value());
        }
        MediaType type = answer.getHeaders().getContentType();
        return ResponseEntity.status(answer.getStatusCode())
                .contentType(type == null ? MediaType.TEXT_PLAIN : type)
                .body(answer.getBody());
    }
}
