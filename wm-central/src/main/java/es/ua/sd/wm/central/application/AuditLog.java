package es.ua.sd.wm.central.application;

import es.ua.sd.wm.central.application.port.out.AuditRepository;
import es.ua.sd.wm.central.domain.AuditAction;
import es.ua.sd.wm.central.domain.AuditEvent;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Auditoría de WM_Central: guarda cada evento de seguridad y de operación en SQLite (tabla
 * audit_log) y escribe además una línea en el log con los mismos campos y siempre el mismo
 * formato, para poder buscar en él:
 *
 * <pre>AUDIT : ts=2026-12-11T10:00:00Z actor=WS-01 ip=10.0.0.5 action=AUTH_OK detail="..."</pre>
 */
public class AuditLog {

    private static final Logger log = LoggerFactory.getLogger("AUDIT");

    private final AuditRepository repository;

    public AuditLog(AuditRepository repository) {
        this.repository = repository;
    }

    /**
     * Registra un evento con la fecha y hora actuales.
     *
     * @param actor  quién lo produce: el id de una WS o de un operario, o un módulo
     * @param ip     desde dónde; null si no se conoce
     * @param action qué ha pasado
     * @param detail parámetros o descripción; puede ser null
     */
    public void record(String actor, String ip, AuditAction action, String detail) {
        AuditEvent event = new AuditEvent(Instant.now().toString(), actor, ip, action, detail);
        log.info("ts={} actor={} ip={} action={} detail=\"{}\"", event.timestamp(), actor,
                ip == null ? "-" : ip, action, detail == null ? "" : detail);
        try {
            repository.save(event);
        } catch (RuntimeException failed) {
            // Si la base de datos falla, el evento queda al menos en el log.
            log.error("Could not save the audit event in the database: {}", failed.getMessage());
        }
    }

    /** Los últimos eventos, del más nuevo al más antiguo. */
    public List<AuditEvent> latest(int limit) {
        return repository.findLatest(limit);
    }
}
