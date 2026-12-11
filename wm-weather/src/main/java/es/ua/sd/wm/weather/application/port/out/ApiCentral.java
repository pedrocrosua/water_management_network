package es.ua.sd.wm.weather.application.port.out;

import es.ua.sd.wm.common.weather.WeatherReading;

/** Lo que WM_W envía a WM_Central a través de API_Central. Cada llamada lleva el token de WM_W. */
public interface ApiCentral {

    /** La lectura del tiempo de una estación, para el Front. */
    void sendReading(WeatherReading reading, String token) throws ApiCentralException;

    /** Hay helada o lluvia: la estación deja de regar. */
    void sendAlert(String stationId, String reason, String token) throws ApiCentralException;

    /** El tiempo vuelve a ser bueno: la estación vuelve a estar disponible. */
    void cancelAlert(String stationId, String token) throws ApiCentralException;
}
