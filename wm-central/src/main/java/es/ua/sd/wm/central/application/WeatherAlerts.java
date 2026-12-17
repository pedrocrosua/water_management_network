package es.ua.sd.wm.central.application;

import es.ua.sd.wm.central.domain.AuditAction;
import es.ua.sd.wm.central.domain.Station;
import es.ua.sd.wm.common.weather.WeatherReading;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Las alertas del clima que envía WM_W a través de API_Central. Una estación con alerta no admite
 * riegos: si está libre pasa a naranja y, si está regando, su riego termina con normalidad y
 * después pasa a naranja. Cuando se cancela la alerta, vuelve a verde.
 *
 * <p>WM_W repite cada aviso cada 4 s (así, si algo se cae, en 4 s vuelve a estar todo al día).
 * Por eso aquí solo se actúa y se audita cuando algo cambia.
 */
public class WeatherAlerts {

    // Quien avisa del clima en la auditoría.
    static final String WEATHER_OFFICE = "WM_W";
    // Los errores de WM_W van a la auditoría: se recortan para que nadie la llene de texto.
    private static final int MAX_ERROR_LENGTH = 200;

    private final StationRegistry registry;
    private final AuditLog audit;
    // Última lectura de cada estación, ordenadas por id. Solo en memoria: WM_W la repite cada 4 s.
    private final Map<String, WeatherReading> readings = new TreeMap<>();

    public WeatherAlerts(StationRegistry registry, AuditLog audit) {
        this.registry = registry;
        this.audit = audit;
    }

    /**
     * Guarda la última lectura del tiempo de una estación. False si la estación no existe.
     * Si WM_W no ha podido leer el tiempo (temperatura null), se audita como error, pero solo
     * la primera vez y cada vez que cambia el error, porque WM_W lo repite cada 4 s.
     */
    public synchronized boolean readingReceived(WeatherReading reading, String ip) {
        if (registry.find(reading.stationId()).isEmpty()) {
            return false;
        }
        WeatherReading previous = readings.get(reading.stationId());
        readings.put(reading.stationId(), reading);
        if (isNewError(previous, reading)) {
            audit.record(WEATHER_OFFICE, ip, AuditAction.ERROR, "Imposible acceder al clima de "
                    + reading.stationId() + " (" + reading.city() + "): " + shorten(reading.message()));
        }
        return true;
    }

    /** La lectura es un error de WM_W y no es el mismo error de la lectura anterior. */
    private static boolean isNewError(WeatherReading previous, WeatherReading reading) {
        if (reading.temperature() != null) {
            return false;
        }
        if (previous == null || previous.temperature() != null) {
            return true;
        }
        return !Objects.equals(previous.message(), reading.message());
    }

    private static String shorten(String text) {
        if (text == null) {
            return "error desconocido";
        }
        if (text.length() > MAX_ERROR_LENGTH) {
            return text.substring(0, MAX_ERROR_LENGTH);
        }
        return text;
    }

    /** Hay helada o lluvia en la ciudad de la estación. False si la estación no existe. */
    public synchronized boolean alert(String stationId, String reason, String ip) {
        Optional<Station> station = registry.find(stationId);
        if (station.isEmpty()) {
            return false;
        }
        if (!station.get().weatherAlert()) {
            registry.startWeatherAlert(stationId);
            audit.record(WEATHER_OFFICE, ip, AuditAction.WEATHER_ALERT, stationId + ": " + reason);
        }
        return true;
    }

    /** El tiempo vuelve a ser bueno en la ciudad de la estación. False si la estación no existe. */
    public synchronized boolean cancel(String stationId, String ip) {
        Optional<Station> station = registry.find(stationId);
        if (station.isEmpty()) {
            return false;
        }
        if (station.get().weatherAlert()) {
            registry.cancelWeatherAlert(stationId);
            audit.record(WEATHER_OFFICE, ip, AuditAction.WEATHER_ALERT_CANCELLED, stationId);
        }
        return true;
    }

    /** La última lectura de cada estación. */
    public synchronized List<WeatherReading> latestReadings() {
        return new ArrayList<>(readings.values());
    }
}
