package es.ua.sd.wm.central.application;

import es.ua.sd.wm.central.application.port.out.AuditRepository;
import es.ua.sd.wm.central.domain.AuditAction;
import es.ua.sd.wm.central.domain.AuditEvent;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/** Test unitario: la base de datos se sustituye por una lista. */
class AuditLogTest {

    private final List<AuditEvent> saved = new ArrayList<>();

    private final AuditRepository repository = new AuditRepository() {
        @Override
        public void save(AuditEvent event) {
            saved.add(event);
        }

        @Override
        public List<AuditEvent> findLatest(int limit) {
            return saved.reversed().stream().limit(limit).toList();
        }
    };

    @Test
    void recordSavesWhenWhoFromWhereWhatAndTheDetail() {
        new AuditLog(repository).record("WS-01", "10.0.0.5", AuditAction.AUTH_OK, "Autenticada");

        assertThat(saved).singleElement().satisfies(event -> {
            assertThat(Instant.parse(event.timestamp())).isCloseTo(Instant.now(), within(5, ChronoUnit.SECONDS));
            assertThat(event.actor()).isEqualTo("WS-01");
            assertThat(event.ip()).isEqualTo("10.0.0.5");
            assertThat(event.action()).isEqualTo(AuditAction.AUTH_OK);
            assertThat(event.detail()).isEqualTo("Autenticada");
        });
    }

    @Test
    void latestReturnsTheNewestEventsFirst() {
        AuditLog audit = new AuditLog(repository);
        audit.record("WS-01", null, AuditAction.LEAK, null);
        audit.record("WS-01", null, AuditAction.LEAK_CLEARED, null);

        assertThat(audit.latest(1)).extracting(AuditEvent::action).containsExactly(AuditAction.LEAK_CLEARED);
    }

    @Test
    void aDatabaseFailureDoesNotStopTheSystem() {
        AuditRepository broken = new AuditRepository() {
            @Override
            public void save(AuditEvent event) {
                throw new IllegalStateException("disk full");
            }

            @Override
            public List<AuditEvent> findLatest(int limit) {
                return List.of();
            }
        };

        assertDoesNotThrow(() -> new AuditLog(broken).record("WS-01", null, AuditAction.LEAK, null));
    }
}
