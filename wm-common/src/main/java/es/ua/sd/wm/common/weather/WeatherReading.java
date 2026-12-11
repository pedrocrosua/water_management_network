package es.ua.sd.wm.common.weather;

import es.ua.sd.wm.common.validation.Validator;

/**
 * El tiempo en la ciudad de una estación, tal como lo lee WM_W de OpenWeather. Lo comparten WM_W,
 * API_Central y WM_Central, y lo muestra el Front.
 *
 * @param stationId   estación
 * @param city        ciudad consultada, por ejemplo "Alicante,ES"
 * @param temperature temperatura en ºC; null si no se pudo leer
 * @param condition   estado del cielo según OpenWeather ("Clear", "Rain"...); null si no se pudo leer
 * @param alert       true si hay helada (menos de 0 ºC) o lluvia
 * @param message     texto para el Front: la lectura o el error de WM_W
 * @param readAt      cuándo se leyó (ISO-8601)
 */
public record WeatherReading(
        String stationId,
        String city,
        Double temperature,
        String condition,
        boolean alert,
        String message,
        String readAt) {

    public WeatherReading {
        Validator.requireNonEmpty(stationId, "Station id");
        Validator.requireNonEmpty(city, "City");
    }
}
