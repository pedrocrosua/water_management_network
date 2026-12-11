package es.ua.sd.wm.weather.application;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * El fichero de la oficina del clima (weather.txt). Se lee entero en cada ronda, así que cualquier
 * cambio, hecho a mano o desde el menú, se aplica en 4 s como mucho y sin reiniciar nada.
 *
 * <pre>
 * # Las líneas con # son comentarios.
 * 0123456789abcdef0123456789abcdef    primera línea: la API key de OpenWeather
 * TOKEN=...                           el token de API_Central
 * WS-01=Alicante,ES                   una línea por estación: id=ciudad,país
 * </pre>
 */
public class WeatherFile {

    private static final Logger log = LoggerFactory.getLogger(WeatherFile.class);
    private static final String TOKEN_PREFIX = "TOKEN=";

    private final Path path;

    public WeatherFile(Path path) {
        this.path = path;
    }

    /** Lee el fichero. Si falta la API key o el token, quedan vacíos (lo avisa WeatherOffice). */
    public synchronized WeatherSettings load() throws IOException {
        String apiKey = "";
        String token = "";
        Map<String, String> cities = new TreeMap<>();
        for (String rawLine : Files.readAllLines(path, StandardCharsets.UTF_8)) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith(TOKEN_PREFIX)) {
                token = line.substring(TOKEN_PREFIX.length()).trim();
            } else if (!line.contains("=") && apiKey.isEmpty()) {
                apiKey = line;
            } else if (isValidStation(line)) {
                int equals = line.indexOf('=');
                cities.put(line.substring(0, equals).trim(), line.substring(equals + 1).trim());
            } else {
                log.warn("Ignored line of {}: {}", path, line);
            }
        }
        return new WeatherSettings(apiKey, token, cities);
    }

    /** Cambia la ciudad de una estación, o la añade si no estaba. Se aplica en la siguiente ronda. */
    public synchronized void changeCity(String stationId, String city) throws IOException {
        if (!isValidStation(stationId + "=" + city)) {
            throw new IllegalArgumentException(
                    "The station id must be letters, digits and dashes (WS-01) and the city cannot be empty");
        }
        WeatherSettings current = loadOrEmpty();
        Map<String, String> cities = new TreeMap<>(current.cities());
        cities.put(stationId, city);
        save(new WeatherSettings(current.apiKey(), current.alertsToken(), cities));
    }

    /** Cambia la API key de OpenWeather. Se aplica en la siguiente ronda. */
    public synchronized void changeApiKey(String apiKey) throws IOException {
        if (apiKey.isEmpty() || apiKey.contains("=") || apiKey.contains(" ")) {
            throw new IllegalArgumentException("The API key cannot be empty nor contain spaces or '='");
        }
        WeatherSettings current = loadOrEmpty();
        save(new WeatherSettings(apiKey, current.alertsToken(), current.cities()));
    }

    @Override
    public String toString() {
        return path.toString();
    }

    private WeatherSettings loadOrEmpty() throws IOException {
        return Files.exists(path) ? load() : new WeatherSettings("", "", new TreeMap<>());
    }

    /** Una línea "id=ciudad" con un id como los del resto del sistema (WS-01) y una ciudad. */
    private static boolean isValidStation(String line) {
        int equals = line.indexOf('=');
        if (equals < 0) {
            return false;
        }
        String stationId = line.substring(0, equals).trim();
        String city = line.substring(equals + 1).trim();
        return stationId.matches("[A-Za-z0-9-]{1,20}") && !city.isEmpty() && !city.contains("=");
    }

    /** Se reescribe el fichero entero, con los comentarios que explican cada línea. */
    private void save(WeatherSettings settings) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("# Oficina del clima (WM_W). Se vuelve a leer cada 4 segundos: los cambios se aplican sin reiniciar.");
        lines.add("# Primera línea: la API key de OpenWeather.");
        lines.add(settings.apiKey());
        lines.add("# Token de API_Central (el mismo que su variable ALERTS_TOKEN).");
        lines.add(TOKEN_PREFIX + settings.alertsToken());
        lines.add("# Una línea por estación: id=ciudad,código del país (por ejemplo WS-01=Alicante,ES).");
        for (Map.Entry<String, String> station : settings.cities().entrySet()) {
            lines.add(station.getKey() + "=" + station.getValue());
        }
        Files.write(path, lines, StandardCharsets.UTF_8);
    }
}
