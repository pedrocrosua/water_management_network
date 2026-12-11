package es.ua.sd.wm.central.application;

import es.ua.sd.wm.central.application.port.out.CredentialRepository;
import es.ua.sd.wm.central.domain.StationCredentials;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Credenciales en memoria, en lugar de SQLite, para los tests. */
class InMemoryCredentials implements CredentialRepository {

    final Map<String, StationCredentials> stored = new HashMap<>();

    @Override
    public Optional<StationCredentials> find(String stationId) {
        return Optional.ofNullable(stored.get(stationId));
    }

    @Override
    public void save(StationCredentials credentials) {
        stored.put(credentials.stationId(), credentials);
    }

    @Override
    public void delete(String stationId) {
        stored.remove(stationId);
    }
}
