package es.ua.sd.wm.central.infrastructure.persistence;

import es.ua.sd.wm.central.application.port.out.StationKeyRepository;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Guarda las claves de cifrado en la tabla "station_keys" de SQLite. */
@Repository
class JdbcStationKeyRepository implements StationKeyRepository {

    private final JdbcClient jdbc;

    JdbcStationKeyRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<String> find(String stationId) {
        return jdbc.sql("SELECT encryption_key FROM station_keys WHERE station_id = :id")
                .param("id", stationId)
                .query(String.class)
                .optional();
    }

    @Override
    public void save(String stationId, String key) {
        jdbc.sql("""
                        INSERT OR REPLACE INTO station_keys (station_id, encryption_key, created_at)
                        VALUES (:id, :key, :createdAt)""")
                .param("id", stationId)
                .param("key", key)
                .param("createdAt", Instant.now().toString())
                .update();
    }

    @Override
    public void delete(String stationId) {
        jdbc.sql("DELETE FROM station_keys WHERE station_id = :id")
                .param("id", stationId)
                .update();
    }
}
