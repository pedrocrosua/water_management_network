package es.ua.sd.wm.central.application.port.out;

import java.util.Optional;

/** Dónde se guarda la clave de cifrado de cada estación (una por estación). */
public interface StationKeyRepository {

    /** La clave AES-256 en Base64, si la estación tiene una. */
    Optional<String> find(String stationId);

    void save(String stationId, String key);

    void delete(String stationId);
}
