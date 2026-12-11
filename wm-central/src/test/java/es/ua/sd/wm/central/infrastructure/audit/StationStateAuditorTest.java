package es.ua.sd.wm.central.infrastructure.audit;

import es.ua.sd.wm.central.application.AuditLog;
import es.ua.sd.wm.central.application.port.out.AuditRepository;
import es.ua.sd.wm.central.domain.AuditAction;
import es.ua.sd.wm.central.domain.AuditEvent;
import es.ua.sd.wm.central.domain.Station;
import es.ua.sd.wm.common.model.StationState;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StationStateAuditorTest {

    private final List<AuditEvent> saved = new ArrayList<>();

    private final StationStateAuditor auditor = new StationStateAuditor(new AuditLog(new AuditRepository() {
        @Override
        public void save(AuditEvent event) {
            saved.add(event);
        }

        @Override
        public List<AuditEvent> findLatest(int limit) {
            return List.of();
        }
    }));

    @Test
    void onlyRealStateChangesAreAudited() {
        auditor.publish(station(StationState.DISCONNECTED)); // al arrancar: no es un cambio
        auditor.publish(station(StationState.AVAILABLE));
        auditor.publish(station(StationState.AVAILABLE));    // repetido: no se registra

        assertThat(saved).singleElement().satisfies(event -> {
            assertThat(event.actor()).isEqualTo("WS-01");
            assertThat(event.action()).isEqualTo(AuditAction.STATE_CHANGED);
            assertThat(event.detail()).isEqualTo("DISCONNECTED -> AVAILABLE");
        });
    }

    private static Station station(StationState state) {
        return new Station("WS-01", "Parque de Canalejas", state, false);
    }
}
