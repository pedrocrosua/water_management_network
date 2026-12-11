package es.ua.sd.wm.weather.infrastructure.openweather;

import es.ua.sd.wm.weather.application.port.out.WeatherProvider;
import es.ua.sd.wm.weather.application.port.out.WeatherUnavailableException;
import es.ua.sd.wm.weather.domain.CityWeather;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consulta "Current weather data" de OpenWeather (plan gratuito) por HTTPS. La API key va en la
 * URL, así que la URL nunca se escribe en el log ni en los mensajes de error.
 */
public class OpenWeatherClient implements WeatherProvider {

    private static final Duration TIMEOUT = Duration.ofSeconds(3);
    // La respuesta trae muchos más campos (viento, nubes...): solo se leen los que hacen falta.
    private static final JsonMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    /** Las partes de la respuesta que se usan: main.temp y weather[0]. */
    record Answer(Main main, List<Condition> weather) {
    }

    record Main(Double temp) {
    }

    record Condition(String main, String description) {
    }

    private final String url;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();

    public OpenWeatherClient(String url) {
        this.url = url;
    }

    @Override
    public CityWeather current(String city, String apiKey) throws WeatherUnavailableException {
        // units=metric: grados Celsius; lang=es: la descripción en castellano.
        URI uri = URI.create(url + "?q=" + encode(city) + "&appid=" + encode(apiKey) + "&units=metric&lang=es");
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(TIMEOUT).GET().build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException unreachable) {
            // Sin el mensaje de la excepción: podría llevar la URL, y con ella la API key.
            throw new WeatherUnavailableException("OpenWeather no responde");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new WeatherUnavailableException("Consulta a OpenWeather interrumpida");
        }
        return switch (response.statusCode()) {
            case 200 -> parse(city, response.body());
            case 401 -> throw new WeatherUnavailableException("OpenWeather no acepta la API key (o aún no está activa)");
            case 404 -> throw new WeatherUnavailableException("OpenWeather no encuentra la ciudad " + city);
            case 429 -> throw new WeatherUnavailableException(
                    "Demasiadas consultas a OpenWeather (el plan gratuito permite 60 por minuto)");
            default -> throw new WeatherUnavailableException("OpenWeather ha respondido " + response.statusCode());
        };
    }

    /** Lee del JSON de OpenWeather la temperatura (main.temp) y el tiempo (weather[0]). */
    static CityWeather parse(String city, String body) throws WeatherUnavailableException {
        Answer answer;
        try {
            answer = JSON.readValue(body, Answer.class);
        } catch (JacksonException notJson) {
            throw new WeatherUnavailableException("Respuesta de OpenWeather que no se entiende");
        }
        if (answer.main() == null || answer.main().temp() == null || answer.weather() == null
                || answer.weather().isEmpty()) {
            throw new WeatherUnavailableException("Respuesta de OpenWeather sin temperatura o sin tiempo");
        }
        Condition condition = answer.weather().get(0);
        return new CityWeather(city, answer.main().temp(), condition.main(), condition.description());
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }
}
