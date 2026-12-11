package es.ua.sd.wm.central.application.port.out;

import es.ua.sd.wm.central.domain.AuditEvent;
import java.util.List;

/** Dónde se guardan los eventos de la auditoría. */
public interface AuditRepository {

    void save(AuditEvent event);

    /** Los últimos eventos, del más nuevo al más antiguo. */
    List<AuditEvent> findLatest(int limit);
}
