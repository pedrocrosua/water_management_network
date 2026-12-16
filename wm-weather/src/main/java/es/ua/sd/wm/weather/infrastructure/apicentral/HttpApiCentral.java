package es.ua.sd.wm.weather.infrastructure.apicentral;

import es.ua.sd.wm.common.weather.WeatherReading;
import es.ua.sd.wm.weather.application.port.out.ApiCentral;
import es.ua.sd.wm.weather.application.port.out.ApiCentralException;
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
 * Llama a la API REST de API_Central. En Railway la URL es https://: Java comprueba el certificado,
 * así que nadie puede leer el token por el camino ni hacerse pasar por API_Central.
 */
public class HttpApiCentral implements ApiCentral {

    private static final Logger log = LoggerFactory.getLogger(HttpApiCentral.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(3);

    private final String baseUrl;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    private final JsonMapper json = JsonMapper.builder().build();

    public HttpApiCentral(String apiCentralUrl) {
        this.baseUrl = apiCentralUrl.endsWith("/") ? apiCentralUrl.substring(0, apiCentralUrl.length() - 1)
                : apiCentralUrl;
        if (!baseUrl.startsWith("https://")) {
            log.warn("API_Central URL {} is not HTTPS: the alerts token would travel in clear. Use it only for local tests",
                    apiCentralUrl);
        }
    }

    @Override
    public void sendReading(WeatherReading reading, String token) throws ApiCentralException {
        send(put("/api/weather/" + reading.stationId(), json.writeValueAsString(reading), token));
    }

    @Override
    public void sendAlert(String stationId, String reason, String token) throws ApiCentralException {
        send(put("/api/alerts/" + stationId, json.writeValueAsString(Map.of("reason", reason)), token));
    }

    @Override
    public void cancelAlert(String stationId, String token) throws ApiCentralException {
        send(HttpRequest.newBuilder(URI.create(baseUrl + "/api/alerts/" + stationId))
                .timeout(TIMEOUT)
                .header("X-Alerts-Token", token)
                .DELETE()
                .build());
    }

    private HttpRequest put(String path, String body, String token) {
        return HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(TIMEOUT)
                .header("X-Alerts-Token", token)
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body))
                .build();
    }

    private void send(HttpRequest request) throws ApiCentralException {
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException unreachable) {
            // Aquí acaba también un certificado HTTPS que no es de confianza.
            throw new ApiCentralException("API_Central does not answer (" + unreachable.getClass().getSimpleName() + ")",
                    true);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ApiCentralException("Interrupted while calling API_Central", true);
        }
        int status = response.statusCode();
        if (status == 200 || status == 204) {
            return;
        }
        throw errorFor(status, response.body());
    }

    /** Traduce una respuesta de error de API_Central (código y cuerpo) a un problema de WM_W. */
    static ApiCentralException errorFor(int status, String body) {
        if (status == 404) {
            // WM_Central contesta "Unknown station ..." y API_Central lo reenvía. Cualquier otro 404
            // viene de fuera: por ejemplo, Railway cuando API_Central no tiene ningún despliegue.
            if (body != null && body.startsWith("Unknown station")) {
                return new ApiCentralException("WM_Central does not know this station", false);
            }
            return new ApiCentralException("API_Central does not answer (HTTP 404)", true);
        }
        if (status == 401) {
            return new ApiCentralException("API_Central rejected the token: check the TOKEN= line", false);
        }
        if (status == 503) {
            return new ApiCentralException("WM_Central is not available", true);
        }
        return new ApiCentralException("API_Central answered " + status, status >= 500);
    }
}
