package es.ua.sd.wm.weather.domain;

import java.util.Locale;
import java.util.Set;

/**
 * El tiempo de una ciudad según OpenWeather.
 *
 * @param city        ciudad consultada, por ejemplo "Alicante,ES"
 * @param temperature temperatura en ºC (main.temp)
 * @param condition   grupo del tiempo, en inglés: "Clear", "Rain", "Snow"... (weather[0].main)
 * @param description el tiempo en castellano, por ejemplo "lluvia ligera" (weather[0].description)
 */
public record CityWeather(String city, double temperature, String condition, String description) {

    // Grupos de OpenWeather con los que no se riega: lluvia, llovizna, tormenta y nieve.
    private static final Set<String> BAD_WEATHER = Set.of("Rain", "Drizzle", "Thunderstorm", "Snow");

    /** Por qué no se puede regar, o null si hace buen tiempo: helada (menos de 0 ºC) o lluvia. */
    public String alertReason() {
        if (temperature < 0) {
            return "helada en " + city + " (" + temperatureText() + ")";
        }
        if (BAD_WEATHER.contains(condition)) {
            return "mal tiempo en " + city + " (" + description + ")";
        }
        return null;
    }

    /** Resumen para el Front y el menú, por ejemplo "12.5 ºC, cielo claro". */
    public String summary() {
        return temperatureText() + ", " + description;
    }

    private String temperatureText() {
        return String.format(Locale.ROOT, "%.1f ºC", temperature);
    }
}
