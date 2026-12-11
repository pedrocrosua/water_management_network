package es.ua.sd.wm.registry.central;

/** WM_Central no responde, o responde algo que no se esperaba. */
public class CentralUnavailableException extends RuntimeException {

    public CentralUnavailableException(String message) {
        super(message);
    }
}
