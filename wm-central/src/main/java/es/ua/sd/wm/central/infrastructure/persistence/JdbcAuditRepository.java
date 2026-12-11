package es.ua.sd.wm.central.infrastructure.persistence;

import es.ua.sd.wm.central.application.port.out.AuditRepository;
import es.ua.sd.wm.central.domain.AuditAction;
import es.ua.sd.wm.central.domain.AuditEvent;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Guarda la auditoría en la tabla "audit_log" de SQLite. */
@Repository
class JdbcAuditRepository implements AuditRepository {

    private final JdbcClient jdbc;

    JdbcAuditRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(AuditEvent event) {
        jdbc.sql("""
                        INSERT INTO audit_log (ts, actor, ip, action, detail)
                        VALUES (:ts, :actor, :ip, :action, :detail)""")
                .param("ts", event.timestamp())
                .param("actor", event.actor())
                .param("ip", event.ip())
                .param("action", event.action().name())
                .param("detail", event.detail())
                .update();
    }

    @Override
    public List<AuditEvent> findLatest(int limit) {
        return jdbc.sql("SELECT ts, actor, ip, action, detail FROM audit_log ORDER BY id DESC LIMIT :limit")
                .param("limit", limit)
                .query((row, rowNumber) -> new AuditEvent(
                        row.getString("ts"),
                        row.getString("actor"),
                        row.getString("ip"),
                        AuditAction.valueOf(row.getString("action")),
                        row.getString("detail")))
                .list();
    }
}
