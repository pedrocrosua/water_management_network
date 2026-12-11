package es.ua.sd.wm.weather.application;

import es.ua.sd.wm.common.weather.WeatherReading;
import es.ua.sd.wm.weather.application.port.out.ApiCentral;
import es.ua.sd.wm.weather.application.port.out.ApiCentralException;
import es.ua.sd.wm.weather.application.port.out.WeatherProvider;
import es.ua.sd.wm.weather.application.port.out.WeatherUnavailableException;
import es.ua.sd.wm.weather.domain.CityWeather;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * La oficina del clima. En cada ronda (cada 4 s) lee weather.txt, consulta el tiempo de la ciudad
 * de cada estación y se lo envía a WM_Central a través de API_Central, con la alerta o su
 * cancelación. Se envía todo en cada ronda: si API_Central o WM_Central se caen, en 4 s como
 * mucho vuelve a estar todo al día.
 *
 * <p>Las rondas las hace siempre el mismo hilo; el menú solo lee {@link #status()}.
 */
public class WeatherOffice {

    private static final Logger log = LoggerFactory.getLogger(WeatherOffice.class);

    private final WeatherFile file;
    private final WeatherProvider provider;
    private final ApiCentral apiCentral;
    // Estaciones con alerta según la última lectura buena: si no hay datos del tiempo, se mantiene.
    private final Set<String> stationsInAlert = new HashSet<>();
    // Lo último que se escribió en el log de cada estación: solo se escribe cuando cambia.
    private final Map<String, String> lastLogLines = new HashMap<>();
    private String lastProblem;
    // El resultado de la última ronda, para el menú (lo lee otro hilo).
    private volatile List<String> lastStatus = List.of("No check has finished yet");

    public WeatherOffice(WeatherFile file, WeatherProvider provider, ApiCentral apiCentral) {
        this.file = file;
        this.provider = provider;
        this.apiCentral = apiCentral;
    }

    /** Una ronda: todas las estaciones del fichero. */
    public void checkAll() {
        List<String> status = new ArrayList<>();
        try {
            WeatherSettings settings = file.load();
            if (settings.apiKey().isEmpty()) {
                status.add(problem("The first line of " + file + " must be the OpenWeather API key"));
            } else if (settings.alertsToken().isEmpty()) {
                status.add(problem("Missing line TOKEN=... in " + file + ": API_Central would reject everything"));
            } else {
                // Si dos estaciones están en la misma ciudad, se consulta una sola vez por ronda.
                Map<String, CityWeather> weatherByCity = new HashMap<>();
                for (Map.Entry<String, String> station : settings.cities().entrySet()) {
                    status.add(check(station.getKey(), station.getValue(), settings, weatherByCity));
                }
                problem(null);
            }
        } catch (IOException cannotRead) {
            status.add(problem("Cannot read " + file + ": " + cannotRead.getMessage()));
        } catch (ApiCentralException unavailable) {
            status.add(problem(unavailable.getMessage() + " (retrying every 4 s)"));
        }
        lastStatus = List.copyOf(status);
    }

    /** El resultado de la última ronda, una línea por estación. */
    public List<String> status() {
        return lastStatus;
    }

    /**
     * Consulta el tiempo de una estación y se lo envía a WM_Central. Devuelve la línea para el
     * menú. Lanza la excepción solo si API_Central o WM_Central no contestan: así se corta la ronda.
     */
    private String check(String stationId, String city, WeatherSettings settings,
                         Map<String, CityWeather> weatherByCity) throws ApiCentralException {
        String now = Instant.now().toString();
        CityWeather weather = weatherByCity.get(city);
        if (weather == null) {
            try {
                weather = provider.current(city, settings.apiKey());
                weatherByCity.put(city, weather);
            } catch (WeatherUnavailableException noWeather) {
                // Sin datos del tiempo no se toca la alerta (sigue la última decisión), pero el Front ve el problema.
                WeatherReading reading = new WeatherReading(stationId, city, null, null,
                        stationsInAlert.contains(stationId), noWeather.getMessage(), now);
                return send(reading, null, settings.alertsToken(), "ERROR: " + noWeather.getMessage());
            }
        }
        String reason = weather.alertReason();
        WeatherReading reading = new WeatherReading(stationId, city, weather.temperature(), weather.condition(),
                reason != null, weather.summary(), now);
        String result = send(reading, reason, settings.alertsToken(),
                weather.summary() + (reason == null ? ", OK" : " -> ALERT: " + reason));
        if (reason == null) {
            stationsInAlert.remove(stationId);
        } else {
            stationsInAlert.add(stationId);
        }
        return result;
    }

    /**
     * Envía la lectura y, si se conoce el tiempo, la alerta o su cancelación. reason es null si hace
     * buen tiempo; si no hay datos del tiempo (temperatura null) solo se envía la lectura.
     */
    private String send(WeatherReading reading, String reason, String token, String text) throws ApiCentralException {
        String line = reading.stationId() + "  " + reading.city() + "  " + text;
        try {
            apiCentral.sendReading(reading, token);
            if (reading.temperature() != null && reason != null) {
                apiCentral.sendAlert(reading.stationId(), reason, token);
            } else if (reading.temperature() != null) {
                apiCentral.cancelAlert(reading.stationId(), token);
            }
        } catch (ApiCentralException rejected) {
            if (rejected.unavailable()) {
                throw rejected;
            }
            line = reading.stationId() + "  " + reading.city() + "  ERROR: " + rejected.getMessage();
        }
        logIfChanged(reading.stationId(), line);
        return line;
    }

    private void logIfChanged(String stationId, String line) {
        if (!line.equals(lastLogLines.get(stationId))) {
            lastLogLines.put(stationId, line);
            log.info(">>> {}", line);
        }
    }

    /** Apunta un problema general (o null si ya no lo hay): lo escribe solo si cambia, y avisa al resolverse. */
    private String problem(String text) {
        if (text != null && !text.equals(lastProblem)) {
            log.warn(text);
        }
        if (text == null && lastProblem != null) {
            log.info(">>> Working again after: {}", lastProblem);
        }
        lastProblem = text;
        return text;
    }
}
