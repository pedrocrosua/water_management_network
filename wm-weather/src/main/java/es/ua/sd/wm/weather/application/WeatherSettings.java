package es.ua.sd.wm.weather.application;

import java.util.Map;

/**
 * Lo que hay en weather.txt.
 *
 * @param apiKey      API key de OpenWeather; vacía si falta
 * @param alertsToken token de API_Central para enviar lecturas y alertas; vacío si falta
 * @param cities      la ciudad de cada estación, ordenadas por id
 */
public record WeatherSettings(String apiKey, String alertsToken, Map<String, String> cities) {
}
