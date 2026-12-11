package es.ua.sd.wm.monitor.application.port.out;

import es.ua.sd.wm.monitor.application.port.in.CentralEvents;
import es.ua.sd.wm.monitor.domain.StationIdentity;
import java.io.IOException;

/** Enlace con WM_Central. La aplicación no sabe que es un socket. */
public interface CentralConnection extends AutoCloseable {

    /**
     * Conecta y autentica la estación: demuestra que tiene su authKey sin enviarla.
     *
     * @param events recibe lo que WM_Central envíe después (cambios de estado y revocación de la clave)
     * @return el estado que WM_Central dio a la estación y su clave de cifrado
     * @throws AuthenticationRejectedException si WM_Central no acepta la estación
     * @throws IOException si no se puede llegar a WM_Central
     */
    AuthOk connect(StationIdentity station, String authKey, CentralEvents events) throws IOException;

    /** Avisa a WM_Central de que la estación sigue viva. */
    void sendHealth() throws IOException;

    /** Avisa a WM_Central de una avería (LEAK). */
    void reportLeak() throws IOException;

    /** Avisa a WM_Central de que la avería está reparada (LEAK_CLEARED). */
    void reportLeakCleared() throws IOException;

    boolean isOpen();

    @Override
    void close();

    /** Lo que responde WM_Central al aceptar la estación: su estado y su clave de cifrado. */
    record AuthOk(String state, String reason, String stationKey) {
    }

    /** WM_Central respondió AUTH_KO: reintentar con los mismos datos no sirve. */
    final class AuthenticationRejectedException extends IOException {

        public AuthenticationRejectedException(String reason) {
            super("WM_Central rejected the station: " + reason);
        }
    }
}
