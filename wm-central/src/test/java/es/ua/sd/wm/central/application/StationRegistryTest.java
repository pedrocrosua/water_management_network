package es.ua.sd.wm.central.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import es.ua.sd.wm.central.application.port.out.StationChangePublisher;
import es.ua.sd.wm.central.application.port.out.StationRepository;
import es.ua.sd.wm.central.domain.Station;
import es.ua.sd.wm.common.model.StationState;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Test unitario: dobles en memoria en lugar de SQLite y del panel web. */
class StationRegistryTest {

    private final FakeRepository repository = new FakeRepository();
    private final List<Station> published = new ArrayList<>();
    private final StationChangePublisher publisher = published::add;

    @Test
    void messagesThatCannotBeDecryptedAreShownUntilOneIsUnderstoodAgain() {
        repository.save(new Station("WS-01", "Canalejas", StationState.AVAILABLE, false));
        StationRegistry registry = new StationRegistry(repository, List.of(publisher));
        registry.connect("WS-01");
        published.clear();

        // Por Kafka pueden llegar muchos seguidos: solo se avisa cuando cambia.
        registry.messagesNotUnderstood("WS-01");
        registry.messagesNotUnderstood("WS-01");

        assertThat(registry.find("WS-01").orElseThrow().unreadableMessages()).isTrue();
        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.AVAILABLE);
        assertThat(published).hasSize(1);

        registry.messagesUnderstood("WS-01");
        registry.messagesUnderstood("WS-01");

        assertThat(registry.find("WS-01").orElseThrow().unreadableMessages()).isFalse();
        assertThat(published).hasSize(2);
    }

    @Test
    void authenticatingAgainClearsTheWarningBecauseTheStationReceivesTheRightKey() {
        repository.save(new Station("WS-01", "Canalejas", StationState.AVAILABLE, false));
        StationRegistry registry = new StationRegistry(repository, List.of(publisher));
        registry.connect("WS-01");
        registry.messagesNotUnderstood("WS-01");
        registry.disconnect("WS-01");

        assertThat(registry.find("WS-01").orElseThrow().unreadableMessages()).isTrue();

        registry.connect("WS-01");

        assertThat(registry.find("WS-01").orElseThrow().unreadableMessages()).isFalse();
    }

    @Test
    void onStartEveryStationIsShownAsDisconnected() {
        repository.save(new Station("WS-02", "Jardines", StationState.AVAILABLE, false));
        repository.save(new Station("WS-01", "Canalejas", StationState.IRRIGATING, false));

        StationRegistry registry = new StationRegistry(repository, List.of(publisher));

        assertThat(registry.findAll())
                .extracting(Station::id, Station::state)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("WS-01", StationState.DISCONNECTED),
                        org.assertj.core.groups.Tuple.tuple("WS-02", StationState.DISCONNECTED));
    }

    @Test
    void theDisconnectedStateIsAlsoSavedInTheDatabase() {
        repository.save(new Station("WS-01", "Canalejas", StationState.AVAILABLE, false));

        new StationRegistry(repository, List.of(publisher));

        assertThat(repository.stations.get("WS-01").state()).isEqualTo(StationState.DISCONNECTED);
    }

    @Test
    void outOfServiceOrderSurvivesARestart() {
        repository.save(new Station("WS-01", "Canalejas", StationState.OUT_OF_SERVICE, true));

        StationRegistry registry = new StationRegistry(repository, List.of(publisher));

        assertThat(registry.findAll().getFirst().outOfService()).isTrue();
    }

    @Test
    void everyLoadedStationIsAnnouncedToThePanel() {
        repository.save(new Station("WS-01", "Canalejas", StationState.AVAILABLE, false));

        new StationRegistry(repository, List.of(publisher));

        assertThat(published).extracting(Station::id).containsExactly("WS-01");
    }

    @Test
    void knownStationThatConnectsBecomesAvailable() {
        repository.save(new Station("WS-01", "Canalejas", StationState.DISCONNECTED, false));
        StationRegistry registry = new StationRegistry(repository, List.of(publisher));

        Station station = registry.connect("WS-01");

        assertThat(station.state()).isEqualTo(StationState.AVAILABLE);
        assertThat(repository.stations.get("WS-01").state()).isEqualTo(StationState.AVAILABLE);
    }

    @Test
    void blockedStationThatConnectsStaysOutOfService() {
        repository.save(new Station("WS-01", "Canalejas", StationState.DISCONNECTED, true));
        StationRegistry registry = new StationRegistry(repository, List.of(publisher));

        assertThat(registry.connect("WS-01").state()).isEqualTo(StationState.OUT_OF_SERVICE);
    }

    @Test
    void onlyRegisteredStationsCanConnect() {
        StationRegistry registry = new StationRegistry(repository, List.of(publisher));

        assertThrows(IllegalStateException.class, () -> registry.connect("WS-09"));

        registry.register("WS-09", "New park");
        assertThat(repository.stations.get("WS-09"))
                .isEqualTo(new Station("WS-09", "New park", StationState.DISCONNECTED, false));
        assertThat(registry.connect("WS-09").state()).isEqualTo(StationState.AVAILABLE);
    }

    @Test
    void revokedKeyKeepsTheStationOutOfServiceUntilItAuthenticatesAgain() {
        StationRegistry registry = new StationRegistry(repository, List.of(publisher));
        registry.register("WS-01", "Canalejas");
        registry.connect("WS-01");

        registry.revokeKey("WS-01");
        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.OUT_OF_SERVICE);

        registry.activate("WS-01"); // activarla no basta: le falta la clave
        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.OUT_OF_SERVICE);

        registry.connect("WS-01"); // su Monitor se vuelve a autenticar y recibe una clave nueva
        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.AVAILABLE);
    }

    @Test
    void disconnectedStationIsShownAsDisconnectedAndAnnounced() {
        StationRegistry registry = new StationRegistry(repository, List.of(publisher));
        registry.register("WS-01", "Canalejas");
        registry.connect("WS-01");

        registry.disconnect("WS-01");

        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.DISCONNECTED);
        assertThat(published.getLast().state()).isEqualTo(StationState.DISCONNECTED);
    }

    @Test
    void disconnectingAnUnknownStationDoesNothing() {
        StationRegistry registry = new StationRegistry(repository, List.of(publisher));

        registry.disconnect("WS-77");

        assertThat(registry.find("WS-77")).isEmpty();
        assertThat(published).isEmpty();
    }

    @Test
    void reportedLeakTurnsTheStationRedAndIsAnnounced() {
        StationRegistry registry = new StationRegistry(repository, List.of(publisher));
        registry.register("WS-01", "Canalejas");
        registry.connect("WS-01");

        registry.reportLeak("WS-01");

        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.LEAK);
        assertThat(published.getLast().state()).isEqualTo(StationState.LEAK);
    }

    @Test
    void clearedLeakMakesTheStationAvailableAgain() {
        StationRegistry registry = new StationRegistry(repository, List.of(publisher));
        registry.register("WS-01", "Canalejas");
        registry.connect("WS-01");
        registry.reportLeak("WS-01");

        registry.clearLeak("WS-01");

        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.AVAILABLE);
    }

    @Test
    void clearedLeakOnABlockedStationLeavesItOutOfService() {
        repository.save(new Station("WS-01", "Canalejas", StationState.DISCONNECTED, true));
        StationRegistry registry = new StationRegistry(repository, List.of(publisher));
        registry.register("WS-01", "Canalejas");
        registry.connect("WS-01");
        registry.reportLeak("WS-01");

        registry.clearLeak("WS-01");

        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.OUT_OF_SERVICE);
    }

    @Test
    void clearingWithoutALeakChangesNothing() {
        StationRegistry registry = new StationRegistry(repository, List.of(publisher));
        registry.register("WS-01", "Canalejas");
        registry.connect("WS-01");

        registry.clearLeak("WS-01");

        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.AVAILABLE);
    }

    @Test
    void blockedStationTurnsOrangeAndTheOrderIsSaved() {
        StationRegistry registry = new StationRegistry(repository, List.of(publisher));
        registry.register("WS-01", "Canalejas");
        registry.connect("WS-01");

        registry.block("WS-01");

        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.OUT_OF_SERVICE);
        assertThat(repository.stations.get("WS-01").outOfService()).isTrue();
        assertThat(published.getLast().state()).isEqualTo(StationState.OUT_OF_SERVICE);
    }

    @Test
    void activatedStationTurnsGreenAgain() {
        StationRegistry registry = new StationRegistry(repository, List.of(publisher));
        registry.register("WS-01", "Canalejas");
        registry.connect("WS-01");
        registry.block("WS-01");

        registry.activate("WS-01");

        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.AVAILABLE);
        assertThat(repository.stations.get("WS-01").outOfService()).isFalse();
    }

    @Test
    void blockedDisconnectedStationStaysGreyUntilItConnects() {
        StationRegistry registry = new StationRegistry(repository, List.of(publisher));
        registry.register("WS-01", "Canalejas");
        registry.connect("WS-01");
        registry.disconnect("WS-01");

        registry.block("WS-01");

        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.DISCONNECTED);
        assertThat(registry.connect("WS-01").state()).isEqualTo(StationState.OUT_OF_SERVICE);
    }

    @Test
    void blockedLeakingStationStaysRedUntilTheLeakIsFixed() {
        StationRegistry registry = new StationRegistry(repository, List.of(publisher));
        registry.register("WS-01", "Canalejas");
        registry.connect("WS-01");
        registry.reportLeak("WS-01");

        registry.block("WS-01");

        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.LEAK);
        registry.clearLeak("WS-01");
        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.OUT_OF_SERVICE);
    }

    private static final class FakeRepository implements StationRepository {

        private final Map<String, Station> stations = new LinkedHashMap<>();

        @Override
        public List<Station> findAll() {
            return List.copyOf(stations.values());
        }

        @Override
        public void save(Station station) {
            stations.put(station.id(), station);
        }
    }
}
