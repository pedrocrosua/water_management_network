package es.ua.sd.wm.monitor.infrastructure.registry;

import es.ua.sd.wm.monitor.application.port.out.RegistryClient;
import es.ua.sd.wm.monitor.domain.StationIdentity;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

/**
 * Llama a la API REST de WM_Registry. En Railway la URL es https://: Java comprueba el
 * certificado con sus autoridades de confianza, así que nadie puede hacerse pasar por
 * WM_Registry ni leer la authKey por el camino.
 */
public class HttpRegistryClient implements RegistryClient {

    private static final Logger log = LoggerFactory.getLogger(HttpRegistryClient.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    /** Respuesta del alta. */
    record SignUpAnswer(String stationId, String location, String authKey) {
    }

    private final String registryUrl;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    private final JsonMapper json = JsonMapper.builder().build();

    public HttpRegistryClient(String registryUrl) {
        this.registryUrl = registryUrl.endsWith("/") ? registryUrl.substring(0, registryUrl.length() - 1) : registryUrl;
        if (!this.registryUrl.startsWith("https://")) {
            log.warn("WM_Registry URL {} is not HTTPS: the auth key would travel in clear. Use it only for local tests",
                    registryUrl);
        }
    }

    @Override
    public String signUp(StationIdentity station) throws RegistryException {
        String body = json.writeValueAsString(Map.of("location", station.location()));
        HttpRequest request = HttpRequest.newBuilder(stationUri(station.id()))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> response = send(request);
        return switch (response.statusCode()) {
            case 201 -> json.readValue(response.body(), SignUpAnswer.class).authKey();
            case 409 -> throw new RegistryException("the station is already registered");
            case 400 -> throw new RegistryException("WM_Registry rejected the station id or location");
            case 503 -> throw new RegistryException("WM_Central is not available; try again later");
            default -> throw new RegistryException("WM_Registry answered " + response.statusCode());
        };
    }

    @Override
    public boolean signOff(String stationId, String authKey) throws RegistryException {
        HttpRequest request = HttpRequest.newBuilder(stationUri(stationId))
                .timeout(TIMEOUT)
                .header("X-Auth-Key", authKey)
                .DELETE()
                .build();
        HttpResponse<String> response = send(request);
        return switch (response.statusCode()) {
            case 204 -> true;
            case 404 -> false;
            case 403 -> throw new RegistryException("WM_Registry did not accept the station key");
            case 503 -> throw new RegistryException("WM_Central is not available; try again later");
            default -> throw new RegistryException("WM_Registry answered " + response.statusCode());
        };
    }

    private URI stationUri(String stationId) {
        return URI.create(registryUrl + "/api/stations/" + stationId);
    }

    private HttpResponse<String> send(HttpRequest request) throws RegistryException {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException unreachable) {
            // Aquí acaba también un certificado HTTPS que no es de confianza.
            throw new RegistryException("cannot reach WM_Registry (" + unreachable.getMessage() + ")");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new RegistryException("interrupted while waiting for WM_Registry");
        }
    }
}
