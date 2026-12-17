package es.ua.sd.wm.central.infrastructure.web;

import es.ua.sd.wm.central.application.AuditLog;
import es.ua.sd.wm.central.domain.AuditEvent;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Los últimos eventos de la auditoría para el panel de monitorización: los mismos que el Front
 * ve a través de API_Central. Sin token, como el resto del panel.
 */
@RestController
class EventController {

    private static final int DEFAULT_EVENTS = 30;
    private static final int MAX_EVENTS = 200;

    private final AuditLog audit;

    EventController(AuditLog audit) {
        this.audit = audit;
    }

    /** Del más nuevo al más antiguo (30 si no se dice cuántos). */
    @GetMapping("/api/events")
    List<AuditEvent> events(@RequestParam(defaultValue = "30") int limit) {
        if (limit < 1 || limit > MAX_EVENTS) {
            limit = DEFAULT_EVENTS;
        }
        return audit.latest(limit);
    }
}
