package es.ua.sd.wm.central.application.port.out;

import es.ua.sd.wm.central.domain.StationCredentials;
import java.util.Optional;

/** Dónde se guardan las credenciales de las estaciones registradas. */
public interface CredentialRepository {

    Optional<StationCredentials> find(String stationId);

    void save(StationCredentials credentials);

    void delete(String stationId);
}
