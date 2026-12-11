package es.ua.sd.wm.engine.application;

import static org.assertj.core.api.Assertions.assertThat;

import es.ua.sd.wm.common.event.CommandAck;
import es.ua.sd.wm.common.event.CommandType;
import es.ua.sd.wm.common.event.IrrigationEnded;
import es.ua.sd.wm.common.event.StationCommand;
import es.ua.sd.wm.common.event.StationEvent;
import es.ua.sd.wm.common.event.Telemetry;
import es.ua.sd.wm.common.model.EndReason;
import es.ua.sd.wm.engine.domain.LeakSensor;
import es.ua.sd.wm.engine.domain.Valve;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** La lógica de riego del Engine, con un caudal fijo y una lista en memoria en lugar de Kafka. */
class IrrigationControllerTest {

    private static final double FLOW_LITRES_PER_MINUTE = 30.0;

    private final Valve valve = new Valve();
    private final LeakSensor sensor = new LeakSensor();
    private final List<StationEvent> published = new ArrayList<>();
    private final InMemoryIrrigationBackup backup = new InMemoryIrrigationBackup();
    private final IrrigationController controller =
            new IrrigationController(valve, sensor, () -> FLOW_LITRES_PER_MINUTE, published::add, backup);

    @Test
    void startOpensTheValveAndIsAccepted() {
        controller.execute(start("R1", 60));

        assertThat(valve.isOpen()).isTrue();
        assertThat(published).containsExactly(new CommandAck("R1", "WS-01", CommandType.START, true, null));
    }

    @Test
    void startIsRejectedWhileThereIsALeak() {
        sensor.simulateLeak();

        controller.execute(start("R1", 60));

        assertThat(valve.isOpen()).isFalse();
        assertThat(published).containsExactly(
                new CommandAck("R1", "WS-01", CommandType.START, false, "The station has a leak"));
    }

    @Test
    void startIsRejectedWhileAlreadyIrrigating() {
        controller.execute(start("R1", 60));

        controller.execute(start("R2", 60));

        assertThat(published.getLast()).isEqualTo(
                new CommandAck("R2", "WS-01", CommandType.START, false, "The station is already irrigating"));
    }

    @Test
    void everySecondOfIrrigationPublishesTheFlowAndTheWaterSoFar() {
        controller.execute(start("R1", 60));

        controller.tick();
        controller.tick();

        assertThat(published.getLast()).isEqualTo(new Telemetry("R1", "WS-01", "FO-001", 30.0, 1.0, 2));
    }

    @Test
    void reachingTheTimeLimitClosesTheValveAndPublishesTheSummary() {
        controller.execute(start("R1", 3));

        controller.tick();
        controller.tick();
        controller.tick();

        assertThat(valve.isOpen()).isFalse();
        assertThat(published.getLast()).isEqualTo(
                new IrrigationEnded("R1", "WS-01", "FO-001", 1.5, 3, EndReason.TIME_LIMIT));
    }

    @Test
    void stoppingFromTheStationMenuEndsTheIrrigation() {
        controller.execute(start("R1", 60));
        controller.tick();

        boolean stopped = controller.stopFromStation();

        assertThat(stopped).isTrue();
        assertThat(valve.isOpen()).isFalse();
        assertThat(published.getLast()).isEqualTo(
                new IrrigationEnded("R1", "WS-01", "FO-001", 0.5, 1, EndReason.MANUAL_STOP));
    }

    @Test
    void stoppingFromTheMenuWithoutAnIrrigationDoesNothing() {
        assertThat(controller.stopFromStation()).isFalse();
        assertThat(published).isEmpty();
    }

    @Test
    void stopOrderEndsTheIrrigationWithTheGivenReason() {
        controller.execute(start("R1", 60));

        controller.execute(new StationCommand("R1", CommandType.STOP, "WS-01", null, null, EndReason.LEAK));

        assertThat(valve.isOpen()).isFalse();
        assertThat(published).contains(
                new IrrigationEnded("R1", "WS-01", "FO-001", 0.0, 0, EndReason.LEAK),
                new CommandAck("R1", "WS-01", CommandType.STOP, true, null));
    }

    @Test
    void nothingIsPublishedWhileNotIrrigating() {
        controller.tick();

        assertThat(published).isEmpty();
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void deniedManualIrrigationIsShownAndTheValveStaysClosed(CapturedOutput screen) {
        controller.execute(new StationCommand("R1", CommandType.DENIED, "WS-01", null, null, null));

        assertThat(screen).contains("WM_Central did not authorize the manual irrigation");
        assertThat(valve.isOpen()).isFalse();
        assertThat(published).isEmpty();
    }

    @Test
    void losingTheMonitorDuringAnIrrigationClosesTheValve() {
        controller.execute(start("R1", 60));
        controller.tick();

        controller.monitorLost();

        assertThat(valve.isOpen()).isFalse();
        assertThat(published.getLast()).isEqualTo(
                new IrrigationEnded("R1", "WS-01", "FO-001", 0.5, 1, EndReason.DISCONNECTED));
    }

    @Test
    void revokedKeyDuringAnIrrigationClosesTheValve() {
        controller.execute(start("R1", 60));
        controller.tick();

        controller.keyRevoked();

        assertThat(valve.isOpen()).isFalse();
        assertThat(published.getLast()).isEqualTo(
                new IrrigationEnded("R1", "WS-01", "FO-001", 0.5, 1, EndReason.KEY_REVOKED));
    }

    @Test
    void startIsRejectedWhileTheMonitorIsLost() {
        controller.monitorLost();

        controller.execute(start("R1", 60));

        assertThat(valve.isOpen()).isFalse();
        assertThat(published).containsExactly(
                new CommandAck("R1", "WS-01", CommandType.START, false, "Averiada: WM_WS_M is not running"));
    }

    @Test
    void startIsAcceptedAgainWhenTheMonitorIsBack() {
        controller.monitorLost();
        controller.monitorBack();

        controller.execute(start("R1", 60));

        assertThat(valve.isOpen()).isTrue();
    }

    @Test
    void everySecondOfIrrigationIsAlsoSavedInTheBackup() {
        controller.execute(start("R1", 60));

        controller.tick();

        assertThat(backup.saved).isEqualTo(new Telemetry("R1", "WS-01", "FO-001", 30.0, 0.5, 1));
    }

    @Test
    void theBackupIsDeletedWhenTheIrrigationEnds() {
        controller.execute(start("R1", 60));
        controller.tick();

        controller.stopFromStation();

        assertThat(backup.saved).isNull();
    }

    @Test
    void afterAFailureTheSavedIrrigationIsSentAsItsFinalState() {
        backup.saved = new Telemetry("R1", "WS-01", "FO-001", 20.0, 3.5, 7);

        controller.recoverInterruptedIrrigation();

        assertThat(published).containsExactly(new IrrigationEnded("R1", "WS-01", "FO-001", 3.5, 7, EndReason.LEAK));
        assertThat(backup.saved).isNull();
        assertThat(valve.isOpen()).isFalse();
    }

    @Test
    void nothingIsSentWhenNoIrrigationWasInterrupted() {
        controller.recoverInterruptedIrrigation();

        assertThat(published).isEmpty();
    }

    private static StationCommand start(String requestId, int limitSeconds) {
        return new StationCommand(requestId, CommandType.START, "WS-01", "FO-001", limitSeconds, null);
    }
}
