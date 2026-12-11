package es.ua.sd.wm.monitor.application;

import static org.assertj.core.api.Assertions.assertThat;

import es.ua.sd.wm.monitor.application.port.out.RegistryClient;
import es.ua.sd.wm.monitor.domain.StationIdentity;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** Alta y baja con un WM_Registry en memoria. */
class StationRegistrationTest {

    private final StationIdentity station = new StationIdentity("WS-01", "Park");
    private final InMemoryCredentials credentials = new InMemoryCredentials();
    private final FakeRegistry registry = new FakeRegistry();
    private final RecordingEngine engine = new RecordingEngine();
    private final StationMonitor monitor = new StationMonitor(station, new FakeCentral(), credentials, engine,
            Duration.ofMillis(20), Duration.ofMillis(20));
    private final StationRegistration registration = new StationRegistration(station, registry, credentials, monitor);

    @Test
    void signUpSavesTheAuthKeyGivenByTheRegistry() {
        String answer = registration.signUp();

        assertThat(answer).contains("registered in WM_Registry");
        assertThat(credentials.authKey).isEqualTo(FakeRegistry.AUTH_KEY);
    }

    @Test
    void aRegisteredStationDoesNotSignUpAgain() {
        credentials.authKey = "old-key";

        assertThat(registration.signUp()).contains("already registered");
        assertThat(registry.signUps).isZero();
        assertThat(credentials.authKey).isEqualTo("old-key");
    }

    @Test
    void aFailedSignUpLeavesTheStationUnregistered() {
        registry.failure = new RegistryClient.RegistryException("the station is already registered");

        assertThat(registration.signUp()).isEqualTo("Sign-up failed: the station is already registered");
        assertThat(credentials.authKey).isNull();
    }

    @Test
    void signOffSendsTheAuthKeyDeletesTheCredentialsAndTheEngineForgetsTheKey() {
        credentials.authKey = "my-key";

        assertThat(registration.signOff()).contains("signed off");
        assertThat(registry.signOffKey).isEqualTo("my-key");
        assertThat(credentials.authKey).isNull();
        assertThat(engine.revocations.get()).isEqualTo(1);
    }

    @Test
    void aFailedSignOffKeepsTheCredentials() {
        credentials.authKey = "my-key";
        registry.failure = new RegistryClient.RegistryException("WM_Central is not available; try again later");

        assertThat(registration.signOff()).startsWith("Sign-off failed: WM_Central is not available");
        assertThat(credentials.authKey).isEqualTo("my-key");
    }

    private static final class FakeRegistry implements RegistryClient {

        static final String AUTH_KEY = "auth-key-from-registry";

        RegistryException failure;
        int signUps;
        String signOffKey;

        @Override
        public String signUp(StationIdentity station) throws RegistryException {
            signUps++;
            if (failure != null) {
                throw failure;
            }
            return AUTH_KEY;
        }

        @Override
        public boolean signOff(String stationId, String authKey) throws RegistryException {
            if (failure != null) {
                throw failure;
            }
            signOffKey = authKey;
            return true;
        }
    }
}
