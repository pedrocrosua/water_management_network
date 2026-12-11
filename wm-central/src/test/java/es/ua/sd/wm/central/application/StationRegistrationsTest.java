package es.ua.sd.wm.central.application;

import es.ua.sd.wm.central.application.port.out.AuditRepository;
import es.ua.sd.wm.central.application.port.out.CredentialRepository;
import es.ua.sd.wm.central.application.port.out.StationRepository;
import es.ua.sd.wm.central.domain.AuditAction;
import es.ua.sd.wm.central.domain.AuditEvent;
import es.ua.sd.wm.central.domain.Station;
import es.ua.sd.wm.central.domain.StationCredentials;
import es.ua.sd.wm.common.model.RegistrationResult;
import es.ua.sd.wm.common.model.StationState;
import es.ua.sd.wm.common.model.UnregistrationResult;
import es.ua.sd.wm.common.security.MessageCipher;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Test unitario: credenciales, estaciones y auditoría en memoria. */
class StationRegistrationsTest {

    private final Map<String, StationCredentials> stored = new HashMap<>();
    private final List<AuditEvent> audited = new ArrayList<>();
    private final StationRegistry stations = new StationRegistry(new InMemoryStations(), List.of());
    private final StationRegistrations registrations =
            new StationRegistrations(new InMemoryCredentials(), stations, new AuditLog(new InMemoryAudit()));
    private final String authKey = MessageCipher.newKey();

    @Test
    void registerSavesTheCredentialsAndCreatesTheStationDisconnected() {
        RegistrationResult result = registrations.register("WS-04", "Parque Lo Morant", authKey, "88.1.2.3");

        assertThat(result).isEqualTo(RegistrationResult.REGISTERED);
        assertThat(stored.get("WS-04").authKey()).isEqualTo(authKey);
        assertThat(stations.find("WS-04")).hasValueSatisfying(station -> {
            assertThat(station.location()).isEqualTo("Parque Lo Morant");
            assertThat(station.state()).isEqualTo(StationState.DISCONNECTED);
        });
        assertThat(audited).extracting(AuditEvent::action, AuditEvent::ip)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(AuditAction.REGISTERED, "88.1.2.3"));
    }

    @Test
    void aSecondRegistrationDoesNotReplaceTheCredentials() {
        registrations.register("WS-04", "Parque Lo Morant", authKey, "88.1.2.3");

        RegistrationResult result = registrations.register("WS-04", "Otro sitio", MessageCipher.newKey(), "6.6.6.6");

        assertThat(result).isEqualTo(RegistrationResult.ALREADY_REGISTERED);
        assertThat(stored.get("WS-04").authKey()).isEqualTo(authKey);
        assertThat(audited).last().extracting(AuditEvent::action).isEqualTo(AuditAction.ACCESS_DENIED);
    }

    @Test
    void aKeyThatIsNotAes256IsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> registrations.register("WS-04", "Parque Lo Morant", "short", "88.1.2.3"));
        assertThat(stored).isEmpty();
    }

    @Test
    void onlyTheStationWithItsAuthKeyCanUnregister() {
        registrations.register("WS-04", "Parque Lo Morant", authKey, "88.1.2.3");

        assertThat(registrations.unregister("WS-04", MessageCipher.newKey(), "6.6.6.6"))
                .isEqualTo(UnregistrationResult.WRONG_KEY);
        assertThat(registrations.unregister("WS-04", null, "6.6.6.6"))
                .isEqualTo(UnregistrationResult.WRONG_KEY);
        assertThat(stored).containsKey("WS-04");

        assertThat(registrations.unregister("WS-04", authKey, "88.1.2.3"))
                .isEqualTo(UnregistrationResult.UNREGISTERED);
        assertThat(stored).isEmpty();
        assertThat(audited).last().extracting(AuditEvent::action).isEqualTo(AuditAction.UNREGISTERED);
    }

    @Test
    void unregisteringAnUnknownStationSaysItIsNotRegistered() {
        assertThat(registrations.unregister("WS-99", authKey, "88.1.2.3"))
                .isEqualTo(UnregistrationResult.NOT_REGISTERED);
    }

    private final class InMemoryCredentials implements CredentialRepository {

        @Override
        public Optional<StationCredentials> find(String stationId) {
            return Optional.ofNullable(stored.get(stationId));
        }

        @Override
        public void save(StationCredentials credentials) {
            stored.put(credentials.stationId(), credentials);
        }

        @Override
        public void delete(String stationId) {
            stored.remove(stationId);
        }
    }

    private final class InMemoryAudit implements AuditRepository {

        @Override
        public void save(AuditEvent event) {
            audited.add(event);
        }

        @Override
        public List<AuditEvent> findLatest(int limit) {
            return List.of();
        }
    }

    private static final class InMemoryStations implements StationRepository {

        private final List<Station> stations = new ArrayList<>();

        @Override
        public List<Station> findAll() {
            return List.copyOf(stations);
        }

        @Override
        public void save(Station station) {
            stations.removeIf(stored -> stored.id().equals(station.id()));
            stations.add(station);
        }
    }
}
