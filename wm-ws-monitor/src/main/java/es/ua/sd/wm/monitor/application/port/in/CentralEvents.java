package es.ua.sd.wm.monitor.application.port.in;

/** Lo que WM_Central le dice al Monitor después de aceptarlo. */
public interface CentralEvents {

    /**
     * La estación ha cambiado de estado (mensaje STATE). Si está fuera de servicio, reason dice por
     * qué: BLOCKED, KEY_REVOKED o WEATHER; si no, es null.
     */
    void stateChanged(String state, String reason);

    /** WM_Central ha revocado la clave de la estación (KEY_REVOKED) y cierra la conexión. */
    void keyRevoked();

    /**
     * WM_Central ha enviado algo que la estación no entiende: cifrado con otra clave, modificado
     * por el camino o de un tipo inesperado. Después se cierra la conexión y se vuelve a intentar.
     */
    void messageNotUnderstood(String reason);
}
