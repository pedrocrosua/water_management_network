package es.ua.sd.wm.engine.infrastructure.console;

import static org.assertj.core.api.Assertions.assertThat;

import es.ua.sd.wm.common.event.CommandType;
import es.ua.sd.wm.common.event.IrrigationEnded;
import es.ua.sd.wm.common.event.IrrigationRequest;
import es.ua.sd.wm.common.event.StationCommand;
import es.ua.sd.wm.common.event.StationEvent;
import es.ua.sd.wm.engine.application.EncryptionKey;
import es.ua.sd.wm.engine.application.InMemoryIrrigationBackup;
import es.ua.sd.wm.engine.application.IrrigationController;
import es.ua.sd.wm.engine.application.ManualIrrigation;
import es.ua.sd.wm.engine.domain.LeakSensor;
import es.ua.sd.wm.engine.domain.Valve;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** El menú de consola, con líneas escritas en lugar de un teclado real. */
class EngineConsoleTest {

    private final LeakSensor sensor = new LeakSensor();
    private final List<StationEvent> published = new ArrayList<>();
    private final IrrigationController irrigations =
            new IrrigationController(new Valve(), sensor, () -> 20.0, published::add, new InMemoryIrrigationBackup());
    private final List<IrrigationRequest> sentRequests = new ArrayList<>();
    private final EncryptionKey key = new EncryptionKey();
    private final ManualIrrigation manual = new ManualIrrigation(irrigations, sensor, key, sentRequests::add);

    @BeforeEach
    void stationIsAuthenticated() {
        key.set("station-key");
    }
    private final ByteArrayOutputStream screen = new ByteArrayOutputStream();

    @Test
    void optionOneSimulatesALeak() {
        type("1\n");

        assertThat(sensor.isLeaking()).isTrue();
        assertThat(screen.toString()).contains("LEAK simulated");
    }

    @Test
    void optionTwoRepairsTheLeak() {
        type("1\n2\n");

        assertThat(sensor.isLeaking()).isFalse();
        assertThat(screen.toString()).contains("Leak repaired");
    }

    @Test
    void unknownOptionChangesNothing() {
        type("9\n");

        assertThat(sensor.isLeaking()).isFalse();
        assertThat(screen.toString()).contains("Unknown option");
    }

    @Test
    void optionThreeStopsTheCurrentIrrigation() {
        irrigations.execute(new StationCommand("R1", CommandType.START, "WS-01", "FO-001", 60, null));

        type("3\n");

        assertThat(published.getLast()).isInstanceOf(IrrigationEnded.class);
    }

    @Test
    void optionThreeWithoutAnIrrigationSaysSo() {
        type("3\n");

        assertThat(screen.toString()).contains("The station is not irrigating");
    }

    @Test
    void optionFourAsksForTheSecondsAndRequestsAManualIrrigation() {
        manual.stationIdentified("WS-01");

        type("4\n30\n");

        assertThat(sentRequests).singleElement()
                .satisfies(request -> assertThat(request.limitSeconds()).isEqualTo(30));
        assertThat(screen.toString()).contains("Seconds:", "Manual irrigation of 30 s requested to WM_Central");
    }

    @Test
    void optionFourWithWrongSecondsRequestsNothing() {
        manual.stationIdentified("WS-01");

        type("4\nabc\n4\n0\n");

        assertThat(sentRequests).isEmpty();
        assertThat(screen.toString()).contains("Seconds must be a positive whole number");
    }

    @Test
    void optionFiveSimulatesAWrongKeyAndOptionSixRestoresTheRightOne() {
        type("5\n");

        assertThat(key.current()).isNotEqualTo("station-key");
        assertThat(screen.toString()).contains("The Engine now uses a wrong key");

        type("6\n");

        assertThat(key.current()).isEqualTo("station-key");
        assertThat(screen.toString()).contains("The Engine uses the right key again");
    }

    @Test
    void optionFiveIsRefusedWhileIrrigating() {
        irrigations.execute(new StationCommand("R1", CommandType.START, "WS-01", "FO-001", 60, null));

        type("5\n3\n");

        assertThat(key.current()).isEqualTo("station-key");
        assertThat(screen.toString()).contains("Not while irrigating");
    }

    @Test
    void optionFiveWithoutAKeySaysSo() {
        key.forget();

        type("5\n");

        assertThat(key.current()).isNull();
        assertThat(screen.toString()).contains("The Engine has no key yet");
    }

    private void type(String lines) {
        new EngineConsole(sensor, irrigations, manual, key,
                new BufferedReader(new StringReader(lines)), new PrintStream(screen)).run();
    }
}
