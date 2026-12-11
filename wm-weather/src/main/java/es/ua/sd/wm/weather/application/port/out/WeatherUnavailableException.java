package es.ua.sd.wm.weather.application.port.out;

/** No se ha podido saber el tiempo de una ciudad. El mensaje lo ven el menú y el Front. */
public class WeatherUnavailableException extends Exception {

    public WeatherUnavailableException(String message) {
        super(message);
    }
}
