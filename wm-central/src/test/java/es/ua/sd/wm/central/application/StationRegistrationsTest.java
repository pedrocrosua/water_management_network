package es.ua.sd.wm.central.application;

import es.ua.sd.wm.central.application.port.out.StationRepository;
import es.ua.sd.wm.central.domain.AuditAction;
import es.ua.sd.wm.central.domain.AuditEvent;
import es.ua.sd.wm.central.domain.Station;
import es.ua.sd.wm.common.model.RegistrationResult;
import es.ua.sd.wm.common.model.StationState;
import es.ua.sd.wm.common.model.UnregistrationResult;
import es.ua.sd.wm.common.security.MessageCipher;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Test unitario: credenciales, claves, estaciones y auditoría en memoria. */
class StationRegistrationsTest {

    private final InMemoryCredentials credentials = new InMemoryCredentials();
    private final InMemoryStationKeys keys = new InMemoryStationKeys();
    private final RecordingConnections connections = new RecordingConnections();
    private final InMemoryAudit audit = new InMemoryAudit();
    private final StationRegistry stations = new StationRegistry(new InMemoryStations(), List.of());
    private final StationRegistrations registrations =
            new StationRegistrations(credentials, keys, connections, stations, new AuditLog(audit));
    private final String authKey = MessageCipher.newKey();

    @Test
    void registerSavesTheCredentialsAndCreatesTheStationDisconnected() {
        RegistrationResult result = registrations.register("WS-04", "Parque Lo Morant", authKey, "88.1.2.3");

        assertThat(result).isEqualTo(RegistrationResult.REGISTERED);
        assertThat(credentials.stored.get("WS-04").authKey()).isEqualTo(authKey);
        assertThat(stations.find("WS-04")).hasValueSatisfying(station -> {
            assertThat(station.location()).isEqualTo("Parque Lo Morant");
            assertThat(station.state()).isEqualTo(StationState.DISCONNECTED);
        });
        AuditEvent event = audit.events.getLast();
        assertThat(event.action()).isEqualTo(AuditAction.REGISTERED);
        assertThat(event.ip()).isEqualTo("88.1.2.3");
    }

    @Test
    void aSecondRegistrationDoesNotReplaceTheCredentials() {
        registrations.register("WS-04", "Parque Lo Morant", authKey, "88.1.2.3");

        RegistrationResult result = registrations.register("WS-04", "Otro sitio", MessageCipher.newKey(), "6.6.6.6");

        assertThat(result).isEqualTo(RegistrationResult.ALREADY_REGISTERED);
        assertThat(credentials.stored.get("WS-04").authKey()).isEqualTo(authKey);
        assertThat(audit.events.getLast().action()).isEqualTo(AuditAction.ACCESS_DENIED);
    }

    @Test
    void aKeyThatIsNotAes256IsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> registrations.register("WS-04", "Parque Lo Morant", "short", "88.1.2.3"));
        assertThat(credentials.stored).isEmpty();
    }

    @Test
    void onlyTheStationWithItsAuthKeyCanUnregister() {
        registrations.register("WS-04", "Parque Lo Morant", authKey, "88.1.2.3");
        keys.save("WS-04", MessageCipher.newKey());

        assertThat(registrations.unregister("WS-04", MessageCipher.newKey(), "6.6.6.6"))
                .isEqualTo(UnregistrationResult.WRONG_KEY);
        assertThat(registrations.unregister("WS-04", null, "6.6.6.6"))
                .isEqualTo(UnregistrationResult.WRONG_KEY);
        assertThat(credentials.stored).containsKey("WS-04");

        assertThat(registrations.unregister("WS-04", authKey, "88.1.2.3"))
                .isEqualTo(UnregistrationResult.UNREGISTERED);
        assertThat(credentials.stored).isEmpty();
        assertThat(keys.stored).isEmpty(); // su clave de cifrado deja de valer
        assertThat(connections.unregistered).containsExactly("WS-04"); // y su Monitor se queda fuera
        assertThat(audit.events.getLast().action()).isEqualTo(AuditAction.UNREGISTERED);
    }

    @Test
    void unregisteringAnUnknownStationSaysItIsNotRegistered() {
        assertThat(registrations.unregister("WS-99", authKey, "88.1.2.3"))
                .isEqualTo(UnregistrationResult.NOT_REGISTERED);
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
