package es.ua.sd.wm.central.application;

import es.ua.sd.wm.central.application.port.out.StationKeyRepository;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Claves de cifrado en memoria, en lugar de SQLite, para los tests. */
class InMemoryStationKeys implements StationKeyRepository {

    final Map<String, String> stored = new HashMap<>();

    @Override
    public Optional<String> find(String stationId) {
        return Optional.ofNullable(stored.get(stationId));
    }

    @Override
    public void save(String stationId, String key) {
        stored.put(stationId, key);
    }

    @Override
    public void delete(String stationId) {
        stored.remove(stationId);
    }
}
