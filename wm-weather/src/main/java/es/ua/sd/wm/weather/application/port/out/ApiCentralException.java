package es.ua.sd.wm.weather.application.port.out;

/**
 * API_Central no ha aceptado un envío. unavailable es true si API_Central o WM_Central no
 * contestan (no vale la pena seguir con la ronda) y false si ha rechazado este envío en concreto.
 */
public class ApiCentralException extends Exception {

    private final boolean unavailable;

    public ApiCentralException(String message, boolean unavailable) {
        super(message);
        this.unavailable = unavailable;
    }

    public boolean unavailable() {
        return unavailable;
    }
}
