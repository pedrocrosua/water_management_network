package es.ua.sd.wm.central.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import es.ua.sd.wm.central.application.port.out.IrrigationProgressPublisher;
import es.ua.sd.wm.central.application.port.out.IrrigationRepository;
import es.ua.sd.wm.central.application.port.out.OperatorNotifier;
import es.ua.sd.wm.central.application.port.out.OperatorRepository;
import es.ua.sd.wm.central.application.port.out.StationCommandSender;
import es.ua.sd.wm.central.application.port.out.StationRepository;
import es.ua.sd.wm.central.domain.AuditAction;
import es.ua.sd.wm.central.domain.AuditEvent;
import es.ua.sd.wm.central.domain.IrrigationRecord;
import es.ua.sd.wm.central.domain.Operator;
import es.ua.sd.wm.central.domain.Station;
import es.ua.sd.wm.common.event.CommandAck;
import es.ua.sd.wm.common.event.CommandType;
import es.ua.sd.wm.common.event.IrrigationEnded;
import es.ua.sd.wm.common.event.IrrigationRequest;
import es.ua.sd.wm.common.event.NotificationType;
import es.ua.sd.wm.common.event.OperatorNotification;
import es.ua.sd.wm.common.event.StationCommand;
import es.ua.sd.wm.common.event.Telemetry;
import es.ua.sd.wm.common.model.EndReason;
import es.ua.sd.wm.common.model.IrrigationSource;
import es.ua.sd.wm.common.model.StationState;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** El flujo de una petición de riego, con dobles en memoria en lugar de Kafka y SQLite. */
class IrrigationServiceTest {

    private final Map<String, Operator> operators = new HashMap<>();
    private final List<StationCommand> sentCommands = new CopyOnWriteArrayList<>();
    private final List<OperatorNotification> notifications = new CopyOnWriteArrayList<>();
    private final List<Telemetry> shownOnPanel = new CopyOnWriteArrayList<>();
    private final List<IrrigationRecord> savedIrrigations = new CopyOnWriteArrayList<>();
    private final InMemoryOngoingIrrigations ongoing = new InMemoryOngoingIrrigations();
    private final InMemoryAudit audit = new InMemoryAudit();
    private StationRegistry registry;
    private IrrigationService service;

    @BeforeEach
    void createService() {
        registry = new StationRegistry(new InMemoryStations(), List.of());
        registry.register("WS-01", "Canalejas");
        registry.connect("WS-01");
        operators.put("FO-001", new Operator("FO-001", "Ana", true));
        service = newService();
    }

    /** Un servicio con los dobles de este test; crear otro sirve para simular un reinicio. */
    private IrrigationService newService() {
        OperatorRepository operatorRepository = id -> Optional.ofNullable(operators.get(id));
        StationCommandSender commandSender = sentCommands::add;
        OperatorNotifier notifier = notifications::add;
        IrrigationProgressPublisher panel = shownOnPanel::add;
        IrrigationRepository irrigationRepository = savedIrrigations::add;
        return new IrrigationService(registry, operatorRepository, commandSender, notifier,
                List.of(panel), irrigationRepository, ongoing, new AuditLog(audit), Duration.ofMillis(300));
    }

    @AfterEach
    void stopService() {
        service.stop();
    }

    @Test
    void validRequestAsksTheStationToStartAndTellsTheOperatorEachStep() {
        service.request(request("R1", "FO-001", "WS-01"));

        assertThat(notificationTypes()).containsExactly(
                NotificationType.RECEIVED, NotificationType.VALIDATING, NotificationType.AUTHORIZATION_REQUESTED);
        assertThat(sentCommands).singleElement().satisfies(command -> {
            assertThat(command.type()).isEqualTo(CommandType.START);
            assertThat(command.stationId()).isEqualTo("WS-01");
            assertThat(command.operatorId()).isEqualTo("FO-001");
            assertThat(command.limitSeconds()).isEqualTo(60);
        });
    }

    @Test
    void theRequestAndItsDenialAreAuditedWithTheOperatorAndItsIp() {
        service.request(request("R1", "FO-001", "WS-99").withSourceIp("88.1.2.3"));

        assertThat(audit.events).extracting(AuditEvent::action)
                .containsExactly(AuditAction.IRRIGATION_REQUESTED, AuditAction.IRRIGATION_DENIED);
        assertThat(audit.events).allSatisfy(event -> {
            assertThat(event.actor()).isEqualTo("FO-001");
            assertThat(event.ip()).isEqualTo("88.1.2.3");
        });
    }

    @Test
    void aSourceIpThatIsNotAnIpIsNotSaved() {
        service.request(request("R1", "FO-001", "WS-01").withSourceIp("x' OR 1=1"));

        assertThat(audit.events.getFirst().ip()).isNull();
    }

    @Test
    void unknownStationIsDenied() {
        service.request(request("R1", "FO-001", "WS-99"));

        assertDeniedWith("Unknown station WS-99");
    }

    @Test
    void unknownOperatorIsDenied() {
        service.request(request("R1", "FO-009", "WS-01"));

        assertDeniedWith("Unknown operator FO-009");
    }

    @Test
    void inactiveOperatorIsDenied() {
        operators.put("FO-002", new Operator("FO-002", "Luis", false));

        service.request(request("R1", "FO-002", "WS-01"));

        assertDeniedWith("Operator FO-002 is not active");
    }

    @Test
    void stationThatIsNotAvailableIsDenied() {
        registry.reportLeak("WS-01");

        service.request(request("R1", "FO-001", "WS-01"));

        assertDeniedWith("WS-01 is not available (LEAK)");
    }

    @Test
    void secondRequestWhileTheStationIsAnsweringTheFirstIsDenied() {
        service.request(request("R1", "FO-001", "WS-01"));

        service.request(request("R2", "FO-001", "WS-01"));

        assertDeniedWith("WS-01 is already handling another request");
        assertThat(sentCommands).hasSize(1);
    }

    @Test
    void acceptedStartMakesTheStationIrrigateAndAuthorizesTheOperator() {
        service.request(request("R1", "FO-001", "WS-01"));

        service.commandAnswered(new CommandAck("R1", "WS-01", CommandType.START, true, null));

        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.IRRIGATING);
        assertThat(notifications.getLast().type()).isEqualTo(NotificationType.AUTHORIZED);
    }

    @Test
    void rejectedStartIsDeniedWithTheStationReason() {
        service.request(request("R1", "FO-001", "WS-01"));

        service.commandAnswered(new CommandAck("R1", "WS-01", CommandType.START, false, "The station has a leak"));

        assertDeniedWith("The station has a leak");
        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.AVAILABLE);
    }

    @Test
    void stationThatDoesNotAnswerIsDeniedAndCanBeAskedAgain() {
        service.request(request("R1", "FO-001", "WS-01"));

        await().atMost(Duration.ofSeconds(2))
                .until(() -> notifications.getLast().type() == NotificationType.DENIED);
        assertThat(notifications.getLast().message()).isEqualTo("WS-01 did not answer");

        service.request(request("R2", "FO-001", "WS-01"));
        assertThat(sentCommands).hasSize(2);
    }

    @Test
    void lateAcceptedStartIsStoppedAtOnce() {
        service.commandAnswered(new CommandAck("R-OLD", "WS-01", CommandType.START, true, null));

        assertThat(sentCommands).singleElement().satisfies(command -> {
            assertThat(command.type()).isEqualTo(CommandType.STOP);
            assertThat(command.requestId()).isEqualTo("R-OLD");
        });
        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.AVAILABLE);
    }

    @Test
    void telemetryOfTheCurrentIrrigationIsShownOnThePanel() {
        startIrrigation("R1");
        Telemetry telemetry = new Telemetry("R1", "WS-01", "FO-001", 20.0, 1.0, 3);

        service.telemetryReceived(telemetry);

        assertThat(shownOnPanel).containsExactly(telemetry);
    }

    @Test
    void telemetryOfAnUnknownIrrigationIsIgnored() {
        service.telemetryReceived(new Telemetry("R-OLD", "WS-01", "FO-001", 20.0, 1.0, 3));

        assertThat(shownOnPanel).isEmpty();
    }

    @Test
    void endedIrrigationFreesTheStationIsSavedAndSummarizedToTheOperator() {
        startIrrigation("R1");
        IrrigationEnded ended = new IrrigationEnded("R1", "WS-01", "FO-001", 20.25, 60, EndReason.TIME_LIMIT);

        service.irrigationEnded(ended);

        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.AVAILABLE);
        assertThat(savedIrrigations).singleElement().satisfies(saved -> {
            assertThat(saved.stationId()).isEqualTo("WS-01");
            assertThat(saved.operatorId()).isEqualTo("FO-001");
            assertThat(saved.source()).isEqualTo(IrrigationSource.OPERATOR);
            assertThat(saved.limitSeconds()).isEqualTo(60);
            assertThat(saved.totalLitres()).isEqualTo(20.25);
            assertThat(saved.endReason()).isEqualTo(EndReason.TIME_LIMIT);
            assertThat(saved.endedAt()).isAfterOrEqualTo(saved.startedAt());
        });
        OperatorNotification summary = notifications.getLast();
        assertThat(summary.type()).isEqualTo(NotificationType.IRRIGATION_ENDED);
        assertThat(summary.summary()).isEqualTo(ended);
        assertThat(summary.message()).isEqualTo("WS-01 finished (TIME_LIMIT): 20.3 L in 60 s");
    }

    @Test
    void endOfAnUnknownIrrigationIsNotSaved() {
        service.irrigationEnded(new IrrigationEnded("R-OLD", "WS-01", "FO-001", 1.0, 3, EndReason.MANUAL_STOP));

        assertThat(savedIrrigations).isEmpty();
        assertThat(notifications).isEmpty();
    }

    @Test
    void leakDuringAnIrrigationStopsItAndSavesTheWaterSoFar() {
        startIrrigation("R1");
        service.telemetryReceived(new Telemetry("R1", "WS-01", "FO-001", 20.0, 1.5, 5));

        service.leakReported("WS-01");

        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.LEAK);
        assertThat(sentCommands.getLast())
                .isEqualTo(new StationCommand("R1", CommandType.STOP, "WS-01", null, null, EndReason.LEAK));
        assertThat(savedIrrigations).singleElement().satisfies(saved -> {
            assertThat(saved.totalLitres()).isEqualTo(1.5);
            assertThat(saved.endReason()).isEqualTo(EndReason.LEAK);
        });
        OperatorNotification summary = notifications.getLast();
        assertThat(summary.type()).isEqualTo(NotificationType.IRRIGATION_ENDED);
        assertThat(summary.summary()).isEqualTo(new IrrigationEnded("R1", "WS-01", "FO-001", 1.5, 5, EndReason.LEAK));
        assertThat(summary.message()).isEqualTo("WS-01 finished (LEAK): 1.5 L in 5 s");
    }

    @Test
    void endSentByTheEngineAfterTheLeakIsNotSavedTwice() {
        startIrrigation("R1");
        service.leakReported("WS-01");

        service.irrigationEnded(new IrrigationEnded("R1", "WS-01", "FO-001", 1.5, 5, EndReason.LEAK));

        assertThat(savedIrrigations).hasSize(1);
        assertThat(notificationTypes()).containsOnlyOnce(NotificationType.IRRIGATION_ENDED);
        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.LEAK);
    }

    @Test
    void leakWhileTheStationIsAnsweringClosesTheValveIfItOpens() {
        service.request(request("R1", "FO-001", "WS-01"));
        service.leakReported("WS-01");

        service.commandAnswered(new CommandAck("R1", "WS-01", CommandType.START, true, null));

        assertThat(sentCommands.getLast())
                .isEqualTo(new StationCommand("R1", CommandType.STOP, "WS-01", null, null, null));
        assertDeniedWith("WS-01 is no longer available (LEAK)");
        assertThat(savedIrrigations).isEmpty();
    }

    @Test
    void repeatedLeakMessageEndsTheIrrigationOnlyOnce() {
        startIrrigation("R1");

        service.leakReported("WS-01");
        service.leakReported("WS-01");

        assertThat(savedIrrigations).hasSize(1);
        assertThat(sentCommands).filteredOn(command -> command.type() == CommandType.STOP).hasSize(1);
        assertThat(notificationTypes()).containsOnlyOnce(NotificationType.IRRIGATION_ENDED);
    }

    @Test
    void leakInAnotherStationDoesNotStopThisIrrigation() {
        registry.register("WS-02", "Abril");
        registry.connect("WS-02");
        startIrrigation("R1");

        service.leakReported("WS-02");

        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.IRRIGATING);
        assertThat(sentCommands).hasSize(1); // solo el START de WS-01
        assertThat(savedIrrigations).isEmpty();
    }

    @Test
    void blockingAStationStopsItsIrrigationAndSavesTheWaterSoFar() {
        startIrrigation("R1");
        service.telemetryReceived(new Telemetry("R1", "WS-01", "FO-001", 20.0, 2.0, 6));

        service.stationBlocked("WS-01");

        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.OUT_OF_SERVICE);
        assertThat(sentCommands.getLast())
                .isEqualTo(new StationCommand("R1", CommandType.STOP, "WS-01", null, null, EndReason.BLOCKED));
        assertThat(savedIrrigations).singleElement()
                .satisfies(saved -> assertThat(saved.endReason()).isEqualTo(EndReason.BLOCKED));
        assertThat(notifications.getLast().message()).isEqualTo("WS-01 finished (BLOCKED): 2.0 L in 6 s");
    }

    @Test
    void blockedStationDeniesNewRequests() {
        service.stationBlocked("WS-01");

        service.request(request("R1", "FO-001", "WS-01"));

        assertDeniedWith("WS-01 is not available (OUT_OF_SERVICE)");
    }

    @Test
    void deniedRequestFromTheStationMenuIsAnsweredToTheStation() {
        registry.block("WS-01");

        service.request(new IrrigationRequest("R1", IrrigationSource.STATION, null, "WS-01", 30));

        assertThat(sentCommands).containsExactly(new StationCommand("R1", CommandType.DENIED, "WS-01", null, null, null));
        assertThat(notifications).isEmpty();
    }

    @Test
    void leakWithoutAnIrrigationOnlyChangesTheStation() {
        service.leakReported("WS-01");

        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.LEAK);
        assertThat(sentCommands).isEmpty();
        assertThat(savedIrrigations).isEmpty();
        assertThat(notifications).isEmpty();
    }

    @Test
    void monitorDownDuringAnIrrigationStopsItAndSavesTheWaterSoFar() {
        startIrrigation("R1");
        service.telemetryReceived(new Telemetry("R1", "WS-01", "FO-001", 20.0, 1.5, 5));

        service.monitorDisconnected("WS-01");

        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.DISCONNECTED);
        assertThat(sentCommands.getLast())
                .isEqualTo(new StationCommand("R1", CommandType.STOP, "WS-01", null, null, EndReason.DISCONNECTED));
        assertThat(savedIrrigations).singleElement()
                .satisfies(saved -> assertThat(saved.endReason()).isEqualTo(EndReason.DISCONNECTED));
        assertThat(notifications.getLast().message()).isEqualTo("WS-01 finished (DISCONNECTED): 1.5 L in 5 s");
    }

    @Test
    void monitorDownWithoutAnIrrigationOnlyChangesTheStation() {
        service.monitorDisconnected("WS-01");

        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.DISCONNECTED);
        assertThat(sentCommands).isEmpty();
        assertThat(savedIrrigations).isEmpty();
    }

    @Test
    void anIrrigationInProgressIsNotLostIfCentralRestarts() {
        startIrrigation("R1");

        // Reinicio: las estaciones quedan desconectadas y otro servicio usa la misma base de datos.
        registry.disconnect("WS-01");
        IrrigationService restarted = newService();
        Station station = restarted.monitorConnected("WS-01");
        restarted.irrigationEnded(new IrrigationEnded("R1", "WS-01", "FO-001", 9.5, 30, EndReason.TIME_LIMIT));
        restarted.stop();

        assertThat(station.state()).isEqualTo(StationState.IRRIGATING);
        assertThat(savedIrrigations).singleElement()
                .satisfies(saved -> assertThat(saved.totalLitres()).isEqualTo(9.5));
        assertThat(notifications.getLast().message()).isEqualTo("WS-01 finished (TIME_LIMIT): 9.5 L in 30 s");
        assertThat(ongoing.findAll()).isEmpty();
    }

    private void startIrrigation(String requestId) {
        service.request(request(requestId, "FO-001", "WS-01"));
        service.commandAnswered(new CommandAck(requestId, "WS-01", CommandType.START, true, null));
    }

    private static IrrigationRequest request(String requestId, String operatorId, String stationId) {
        return new IrrigationRequest(requestId, IrrigationSource.OPERATOR, operatorId, stationId, 60);
    }

    private List<NotificationType> notificationTypes() {
        return notifications.stream().map(OperatorNotification::type).toList();
    }

    private void assertDeniedWith(String reason) {
        assertThat(notifications.getLast().type()).isEqualTo(NotificationType.DENIED);
        assertThat(notifications.getLast().message()).isEqualTo(reason);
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
