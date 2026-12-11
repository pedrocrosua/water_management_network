package es.ua.sd.wm.central.application.port.out;

/** Las conexiones abiertas con los Monitores. La aplicación no sabe que son sockets. */
public interface StationConnections {

    /**
     * Se ha revocado la clave: avisa al Monitor con KEY_REVOKED y cierra su conexión sin dejar
     * la estación desconectada (se queda en naranja).
     */
    void keyRevoked(String stationId);

    /** La estación se ha dado de baja: se cierra su conexión, si la tenía. */
    void unregistered(String stationId);
}
