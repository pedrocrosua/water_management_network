package es.ua.sd.wm.monitor.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import es.ua.sd.wm.common.security.MessageCipher;
import es.ua.sd.wm.monitor.domain.StationIdentity;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** El bucle de vigilancia con un WM_Central en memoria e intervalos muy cortos. */
@Timeout(10)
class StationMonitorTest {

    private static final Duration SHORT = Duration.ofMillis(20);

    private static final String AUTH_KEY = MessageCipher.newKey();

    private final FakeCentral central = new FakeCentral();
    private final InMemoryCredentials credentials = new InMemoryCredentials();
    private final RecordingEngine engine = new RecordingEngine();
    private final StationMonitor monitor = new StationMonitor(new StationIdentity("WS-01", "Park"), central,
            credentials, engine, SHORT, SHORT);
    private Thread running;

    @BeforeEach
    void stationIsRegistered() {
        credentials.authKey = AUTH_KEY;
    }

    @AfterEach
    void stopMonitor() throws InterruptedException {
        monitor.stop();
        if (running != null) {
            running.join(2000);
        }
    }

    @Test
    void stateIsShownWithTheSameColourAndTextAsThePanel() {
        assertThat(StationMonitor.stateText("OUT_OF_SERVICE", null)).isEqualTo("NARANJA - Fuera de Servicio");
        assertThat(StationMonitor.stateText("AVAILABLE", null)).isEqualTo("VERDE - Disponible");
        assertThat(StationMonitor.stateText("SOMETHING_NEW", null)).isEqualTo("SOMETHING_NEW");
    }

    @Test
    void theReasonOfTheOrangeIsShownSoTheWeatherStopIsVisibleInTheStation() {
        assertThat(StationMonitor.stateText("OUT_OF_SERVICE", "WEATHER"))
                .isEqualTo("NARANJA - Fuera de Servicio (alerta meteorológica: no se riega hasta que mejore el tiempo)");
        assertThat(StationMonitor.stateText("OUT_OF_SERVICE", "BLOCKED")).isEqualTo("NARANJA - Fuera de Servicio (bloqueada)");
    }

    @Test
    void authenticatesWithItsAuthKeyAndThenReportsHealthRegularly() {
        startMonitor();

        await().atMost(Duration.ofSeconds(2)).until(() -> central.healthMessages.get() >= 3);
        assertThat(central.connections.get()).isEqualTo(1);
        assertThat(central.lastAuthKey).isEqualTo(AUTH_KEY);
    }

    @Test
    void theKeyGivenByCentralIsPassedToTheEngine() {
        startMonitorAndWaitUntilConnected();

        assertThat(engine.keys).containsExactly(FakeCentral.STATION_KEY);
        assertThat(monitor.status())
                .contains("Registered in WM_Registry: yes")
                .contains("WM_Central: connected, VERDE - Disponible")
                .contains("fingerprint " + MessageCipher.fingerprint(FakeCentral.STATION_KEY));
    }

    @Test
    void anUnregisteredStationWaitsUntilItSignsUpAndChoosesToAuthenticate() throws InterruptedException {
        credentials.authKey = null;
        startMonitor();
        Thread.sleep(200);
        assertThat(central.connections.get()).isZero();
        assertThat(monitor.authenticate()).contains("not registered");

        credentials.authKey = AUTH_KEY; // la opción 1 la ha dado de alta
        assertThat(monitor.authenticate()).isEqualTo("Authenticating in WM_Central...");

        await().atMost(Duration.ofSeconds(2)).until(() -> central.healthMessages.get() >= 1);
    }

    @Test
    void revokedKeyStopsTheConnectionUntilAskedAgainAndTheEngineForgetsTheKey() throws InterruptedException {
        startMonitorAndWaitUntilConnected();

        monitor.keyRevoked(); // KEY_REVOKED, y después WM_Central cierra la conexión
        central.close();
        Thread.sleep(200);

        assertThat(engine.revocations.get()).isEqualTo(1);
        assertThat(central.connections.get()).isEqualTo(1); // no se vuelve a conectar sola
        assertThat(running.isAlive()).isTrue();

        monitor.authenticate();
        await().atMost(Duration.ofSeconds(2)).until(() -> central.connections.get() == 2);
    }

    @Test
    void connectsAgainWhenTheConnectionIsLost() {
        central.closeAfterHealthMessages = 2;

        startMonitor();

        await().atMost(Duration.ofSeconds(2)).until(() -> central.connections.get() >= 2);
    }

    @Test
    void keepsTryingWhileCentralIsUnreachable() {
        central.failedAttemptsBeforeAnswering = 3;

        startMonitor();

        await().atMost(Duration.ofSeconds(2)).until(() -> central.healthMessages.get() >= 1);
        assertThat(central.connections.get()).isEqualTo(4);
    }

    @Test
    void stopsTryingWhenCentralRejectsTheStationUntilAskedAgain() throws InterruptedException {
        central.rejectStation = true;

        startMonitor();
        Thread.sleep(200);

        assertThat(central.connections.get()).isEqualTo(1);
        assertThat(running.isAlive()).isTrue(); // espera a que alguien elija "autenticarse"

        central.rejectStation = false;
        monitor.authenticate();
        await().atMost(Duration.ofSeconds(2)).until(() -> central.healthMessages.get() >= 1);
    }

    @Test
    void engineFaultIsReportedToCentralOnlyOnce() {
        startMonitorAndWaitUntilConnected();

        monitor.engineAnswered(false);
        monitor.engineAnswered(false);

        assertThat(central.reports).containsExactly("LEAK");
    }

    @Test
    void engineWorkingAgainClearsTheLeak() {
        startMonitorAndWaitUntilConnected();

        monitor.engineAnswered(false);
        monitor.engineAnswered(true);

        assertThat(central.reports).containsExactly("LEAK", "LEAK_CLEARED");
    }

    @Test
    void healthyEngineSendsNothingExtra() {
        startMonitorAndWaitUntilConnected();

        monitor.engineAnswered(true);

        assertThat(central.reports).isEmpty();
    }

    @Test
    void lostEngineIsReportedAsALeak() {
        startMonitorAndWaitUntilConnected();

        monitor.engineLost();

        assertThat(central.reports).containsExactly("LEAK");
    }

    @Test
    void leakDetectedWhileCentralIsUnreachableIsSentOnceConnected() {
        monitor.engineAnswered(false);

        startMonitorAndWaitUntilConnected();

        await().atMost(Duration.ofSeconds(2)).until(() -> central.reports.equals(List.of("LEAK")));
    }

    @Test
    void aRejectedAuthenticationSaysWhatToDo() {
        assertThat(StationMonitor.rejectionText("Expired credentials")).isEqualTo(
                "The credentials from WM_Registry have expired: choose 2 to sign off, 1 to sign up again and 3 to authenticate");
        assertThat(StationMonitor.rejectionText("Station not registered"))
                .isEqualTo("Station not registered. Choose 3 to try again");
    }

    private void startMonitorAndWaitUntilConnected() {
        startMonitor();
        await().atMost(Duration.ofSeconds(2)).until(() -> central.healthMessages.get() >= 1);
    }

    private void startMonitor() {
        running = Thread.ofPlatform().start(() -> {
            try {
                monitor.run();
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        });
    }
}
