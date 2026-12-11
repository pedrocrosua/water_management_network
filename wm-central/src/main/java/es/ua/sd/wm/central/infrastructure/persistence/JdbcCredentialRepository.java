package es.ua.sd.wm.central.infrastructure.persistence;

import es.ua.sd.wm.central.application.port.out.CredentialRepository;
import es.ua.sd.wm.central.domain.StationCredentials;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Guarda las credenciales en la tabla "station_credentials" de SQLite. */
@Repository
class JdbcCredentialRepository implements CredentialRepository {

    private final JdbcClient jdbc;

    JdbcCredentialRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<StationCredentials> find(String stationId) {
        return jdbc.sql("SELECT station_id, auth_key, registered_at FROM station_credentials WHERE station_id = :id")
                .param("id", stationId)
                .query((row, rowNumber) -> new StationCredentials(
                        row.getString("station_id"),
                        row.getString("auth_key"),
                        row.getString("registered_at")))
                .optional();
    }

    @Override
    public void save(StationCredentials credentials) {
        jdbc.sql("""
                        INSERT OR REPLACE INTO station_credentials (station_id, auth_key, registered_at)
                        VALUES (:id, :authKey, :registeredAt)""")
                .param("id", credentials.stationId())
                .param("authKey", credentials.authKey())
                .param("registeredAt", credentials.registeredAt())
                .update();
    }

    @Override
    public void delete(String stationId) {
        jdbc.sql("DELETE FROM station_credentials WHERE station_id = :id")
                .param("id", stationId)
                .update();
    }
}
