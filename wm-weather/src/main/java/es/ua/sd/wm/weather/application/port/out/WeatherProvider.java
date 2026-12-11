package es.ua.sd.wm.weather.application.port.out;

import es.ua.sd.wm.weather.domain.CityWeather;

/** De dónde sale el tiempo de cada ciudad: OpenWeather. */
public interface WeatherProvider {

    /** El tiempo actual de la ciudad ("Alicante,ES"). */
    CityWeather current(String city, String apiKey) throws WeatherUnavailableException;
}
