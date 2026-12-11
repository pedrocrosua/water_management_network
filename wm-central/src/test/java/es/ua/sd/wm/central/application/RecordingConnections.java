package es.ua.sd.wm.central.application;

import es.ua.sd.wm.central.application.port.out.StationConnections;
import java.util.ArrayList;
import java.util.List;

/** En lugar de las conexiones reales: apunta a qué estaciones se avisa y se echa. */
class RecordingConnections implements StationConnections {

    final List<String> revoked = new ArrayList<>();
    final List<String> unregistered = new ArrayList<>();

    @Override
    public void keyRevoked(String stationId) {
        revoked.add(stationId);
    }

    @Override
    public void unregistered(String stationId) {
        unregistered.add(stationId);
    }
}
