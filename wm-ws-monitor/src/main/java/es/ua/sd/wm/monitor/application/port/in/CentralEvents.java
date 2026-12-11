package es.ua.sd.wm.monitor.application.port.in;

/** Lo que WM_Central le dice al Monitor después de aceptarlo. */
public interface CentralEvents {

    /** La estación ha cambiado de estado (mensaje STATE). */
    void stateChanged(String state);

    /** WM_Central ha revocado la clave de la estación (KEY_REVOKED) y cierra la conexión. */
    void keyRevoked();
}
