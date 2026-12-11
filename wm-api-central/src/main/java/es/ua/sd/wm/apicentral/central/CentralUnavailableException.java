package es.ua.sd.wm.apicentral.central;

/** WM_Central no contesta: API_Central responde 503. */
public class CentralUnavailableException extends RuntimeException {

    public CentralUnavailableException(String message) {
        super(message);
    }
}
