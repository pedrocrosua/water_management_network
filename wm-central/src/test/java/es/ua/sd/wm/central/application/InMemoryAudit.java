package es.ua.sd.wm.central.application;

import es.ua.sd.wm.central.application.port.out.AuditRepository;
import es.ua.sd.wm.central.domain.AuditEvent;
import java.util.ArrayList;
import java.util.List;

/** Auditoría en memoria, en lugar de SQLite, para los tests. */
class InMemoryAudit implements AuditRepository {

    final List<AuditEvent> events = new ArrayList<>();

    @Override
    public void save(AuditEvent event) {
        events.add(event);
    }

    @Override
    public List<AuditEvent> findLatest(int limit) {
        return List.copyOf(events);
    }
}
