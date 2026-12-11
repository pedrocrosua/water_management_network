package es.ua.sd.wm.central.infrastructure.audit;

import es.ua.sd.wm.central.application.AuditLog;
import es.ua.sd.wm.central.application.port.out.StationChangePublisher;
import es.ua.sd.wm.central.domain.AuditAction;
import es.ua.sd.wm.central.domain.Station;
import es.ua.sd.wm.common.model.StationState;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Audita los cambios de estado de las estaciones. StationRegistry avisa de cada cambio a todos
 * sus StationChangePublisher (panel, Monitores, Kafka y este).
 *
 * <p>Se avisa también cuando el estado se repite, así que aquí se recuerda el último estado de
 * cada estación y solo se registra cuando cambia de verdad.
 */
@Component
class StationStateAuditor implements StationChangePublisher {

    private final AuditLog audit;
    private final Map<String, StationState> lastStates = new HashMap<>();

    StationStateAuditor(AuditLog audit) {
        this.audit = audit;
    }

    @Override
    public synchronized void publish(Station station) {
        StationState previous = lastStates.put(station.id(), station.state());
        // La primera vez que se ve una estación (al arrancar) no es un cambio.
        if (previous != null && previous != station.state()) {
            audit.record(station.id(), null, AuditAction.STATE_CHANGED, previous + " -> " + station.state());
        }
    }
}
