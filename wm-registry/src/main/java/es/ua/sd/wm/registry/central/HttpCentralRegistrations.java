package es.ua.sd.wm.registry.central;

import es.ua.sd.wm.common.model.RegistrationResult;
import es.ua.sd.wm.common.model.UnregistrationResult;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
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
class HttpCentralRegistrations implements CentralRegistrations {

    private final RestClient rest;

    HttpCentralRegistrations(@Value("${central.url}") String centralUrl,
                             @Value("${internal.token}") String internalToken) {
        // Tiempos cortos: si WM_Central no está, la estación recibe un 503 enseguida.
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(5));
        this.rest = RestClient.builder()
                .baseUrl(centralUrl)
                .requestFactory(requestFactory)
                .defaultHeader("X-Internal-Token", internalToken)
                .build();
    }

    @Override
    public RegistrationResult register(String stationId, String location, String authKey, String clientIp) {
        int status = statusOf(rest.put()
                .uri("/internal/registrations/{id}", stationId)
                .header("X-Client-Ip", clientIp)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("location", location, "authKey", authKey)));
        return switch (status) {
            case 201 -> RegistrationResult.REGISTERED;
            case 409 -> RegistrationResult.ALREADY_REGISTERED;
            default -> throw new CentralUnavailableException("WM_Central answered " + status);
        };
    }

    @Override
    public UnregistrationResult unregister(String stationId, String authKey, String clientIp) {
        int status = statusOf(rest.delete()
                .uri("/internal/registrations/{id}", stationId)
                .header("X-Client-Ip", clientIp)
                .header("X-Auth-Key", authKey == null ? "" : authKey)); // sin clave: WM_Central dirá 403
        return switch (status) {
            case 204 -> UnregistrationResult.UNREGISTERED;
            case 404 -> UnregistrationResult.NOT_REGISTERED;
            case 403 -> UnregistrationResult.WRONG_KEY;
            default -> throw new CentralUnavailableException("WM_Central answered " + status);
        };
    }

    @Override
    public Optional<String> find(String stationId) {
        ResponseEntity<String> response;
        try {
            response = rest.get()
                    .uri("/internal/registrations/{id}", stationId)
                    .retrieve()
                    .onStatus(status -> true, (request, answer) -> { }) // se mira el código, sin excepciones
                    .toEntity(String.class);
        } catch (ResourceAccessException unreachable) {
            throw new CentralUnavailableException("WM_Central does not answer: " + unreachable.getMessage());
        }
        int status = response.getStatusCode().value();
        if (status == 200) {
            return Optional.ofNullable(response.getBody());
        }
        if (status == 404) {
            return Optional.empty();
        }
        throw new CentralUnavailableException("WM_Central answered " + status);
    }

    /** Envía la petición y devuelve el código HTTP de la respuesta. */
    private static int statusOf(RestClient.RequestHeadersSpec<?> request) {
        try {
            return request.retrieve()
                    .onStatus(status -> true, (sent, answer) -> { }) // un 4xx no es una excepción: se mira el código
                    .toBodilessEntity()
                    .getStatusCode()
                    .value();
        } catch (ResourceAccessException unreachable) {
            throw new CentralUnavailableException("WM_Central does not answer: " + unreachable.getMessage());
        }
    }
}
