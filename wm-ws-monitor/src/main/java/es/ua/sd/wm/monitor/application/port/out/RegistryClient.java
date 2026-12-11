package es.ua.sd.wm.monitor.application.port.out;

import es.ua.sd.wm.monitor.domain.StationIdentity;

/** La API REST de WM_Registry. La aplicación no sabe que es HTTP. */
public interface RegistryClient {

    /** Da de alta la estación y devuelve su authKey. */
    String signUp(StationIdentity station) throws RegistryException;

    /** Da de baja la estación con su authKey. Devuelve false si WM_Registry no la conocía. */
    boolean signOff(String stationId, String authKey) throws RegistryException;

    /** WM_Registry no ha podido hacer lo pedido. El mensaje es para el usuario. */
    final class RegistryException extends Exception {

        public RegistryException(String message) {
            super(message);
        }
    }
}
