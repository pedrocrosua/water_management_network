package es.ua.sd.wm.monitor.infrastructure.central;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import es.ua.sd.wm.common.protocol.FrameChannel;
import es.ua.sd.wm.common.security.MessageCipher;
import es.ua.sd.wm.monitor.application.port.in.CentralEvents;
import es.ua.sd.wm.monitor.application.port.out.CentralConnection.AuthOk;
import es.ua.sd.wm.monitor.application.port.out.CentralConnection.AuthenticationRejectedException;
import es.ua.sd.wm.monitor.domain.StationIdentity;
import java.io.IOException;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** El adaptador de socket contra un WM_Central falso que habla el protocolo real, con cifrado. */
@Timeout(10)
class SocketCentralConnectionTest {

    private static final StationIdentity STATION = new StationIdentity("WS-01", "Parque de Canalejas");
    private static final String AUTH_KEY = MessageCipher.newKey();
    private static final String STATION_KEY = MessageCipher.newKey();

    private final ServerSocket fakeCentralSocket = new ServerSocket(0);
    private final BlockingQueue<String> receivedByCentral = new LinkedBlockingQueue<>();
    private final CompletableFuture<FrameChannel> centralSide = new CompletableFuture<>();
    private final RecordingEvents events = new RecordingEvents();
    private final SocketCentralConnection connection =
            new SocketCentralConnection("localhost", fakeCentralSocket.getLocalPort(), "88.1.2.3");

    SocketCentralConnectionTest() throws IOException {
    }

    @AfterEach
    void closeEverything() throws IOException {
        connection.close();
        fakeCentralSocket.close();
    }

    @Test
    void authProvesTheAuthKeyWithoutSendingItAndGetsTheStationKey() throws Exception {
        answerAuthWith("AUTH_OK#WS-01#AVAILABLE#" + MessageCipher.encrypt(STATION_KEY, AUTH_KEY));

        AuthOk welcome = connection.connect(STATION, AUTH_KEY, events);

        assertThat(welcome.state()).isEqualTo("AVAILABLE");
        assertThat(welcome.stationKey()).isEqualTo(STATION_KEY);
        String auth = receivedByCentral.poll(2, TimeUnit.SECONDS);
        assertThat(auth).startsWith("AUTH#WS-01#").doesNotContain(AUTH_KEY);
        String[] proof = MessageCipher.decrypt(auth.split("#")[2], AUTH_KEY).split("#");
        assertThat(proof[0]).isEqualTo("WS-01");
        assertThat(Math.abs(System.currentTimeMillis() - Long.parseLong(proof[1]))).isLessThan(5000);
        assertThat(proof[2]).isEqualTo("88.1.2.3");
    }

    @Test
    void rejectedAuthenticationIsReported() {
        answerAuthWith("AUTH_KO#Station not registered");

        assertThatThrownBy(() -> connection.connect(STATION, AUTH_KEY, events))
                .isInstanceOf(AuthenticationRejectedException.class)
                .hasMessageContaining("Station not registered");
    }

    @Test
    void aKeyThatIsNotEncryptedWithTheAuthKeyIsNotFromTheRealCentral() {
        answerAuthWith("AUTH_OK#WS-01#AVAILABLE#" + MessageCipher.encrypt(STATION_KEY, MessageCipher.newKey()));

        assertThatThrownBy(() -> connection.connect(STATION, AUTH_KEY, events))
                .isInstanceOf(AuthenticationRejectedException.class)
                .hasMessageContaining("Cannot decrypt the key");
    }

    @Test
    void healthIsSentEncryptedWithTheStationKey() throws Exception {
        connectAccepted();

        connection.sendHealth();

        String health = receivedByCentral.poll(2, TimeUnit.SECONDS);
        assertThat(health).doesNotContain("HEALTH");
        assertThat(MessageCipher.decrypt(health, STATION_KEY)).isEqualTo("HEALTH#WS-01#OK");
    }

    @Test
    void encryptedStateAndKeyRevocationReachTheApplication() throws Exception {
        connectAccepted();
        FrameChannel central = centralSide.get(2, TimeUnit.SECONDS);

        central.send(MessageCipher.encrypt("STATE#WS-01#AVAILABLE", STATION_KEY));
        central.send(MessageCipher.encrypt("STATE#WS-01#OUT_OF_SERVICE#WEATHER", STATION_KEY));
        central.send(MessageCipher.encrypt("KEY_REVOKED", STATION_KEY));

        assertThat(events.received.poll(2, TimeUnit.SECONDS)).isEqualTo("state AVAILABLE");
        assertThat(events.received.poll(2, TimeUnit.SECONDS)).isEqualTo("state OUT_OF_SERVICE WEATHER");
        assertThat(events.received.poll(2, TimeUnit.SECONDS)).isEqualTo("key revoked");
    }

    @Test
    void aMessageInClearAfterAuthenticatingClosesTheConnection() throws Exception {
        connectAccepted();

        centralSide.get(2, TimeUnit.SECONDS).send("STATE#WS-01#OUT_OF_SERVICE");

        await().atMost(Duration.ofSeconds(2)).until(() -> !connection.isOpen());
        assertThat(events.received).containsExactly("not understood: Unexpected message in clear from WM_Central: STATE");
    }

    @Test
    void aMessageEncryptedWithAnotherKeyIsReportedAndClosesTheConnection() throws Exception {
        connectAccepted();

        // Como si WM_Central y la estación no tuvieran la misma clave.
        String withAnotherKey = MessageCipher.encrypt("STATE#WS-01#AVAILABLE", MessageCipher.newKey());
        centralSide.get(2, TimeUnit.SECONDS).send(withAnotherKey);

        await().atMost(Duration.ofSeconds(2)).until(() -> !connection.isOpen());
        assertThat(events.received).containsExactly("not understood: Wrong key or modified message");
    }

    @Test
    void unreachableCentralIsAnIoError() throws IOException {
        fakeCentralSocket.close();

        assertThatThrownBy(() -> connection.connect(STATION, AUTH_KEY, events)).isInstanceOf(IOException.class);
    }

    private void connectAccepted() throws Exception {
        answerAuthWith("AUTH_OK#WS-01#AVAILABLE#" + MessageCipher.encrypt(STATION_KEY, AUTH_KEY));
        connection.connect(STATION, AUTH_KEY, events);
        receivedByCentral.poll(2, TimeUnit.SECONDS); // el AUTH
    }

    /** Acepta la conexión del Monitor y responde a su primer mensaje (el AUTH). */
    private void answerAuthWith(String answer) {
        Thread.ofPlatform().start(() -> {
            try {
                FrameChannel[] channel = new FrameChannel[1];
                channel[0] = new FrameChannel(fakeCentralSocket.accept(), message -> {
                    receivedByCentral.add(message);
                    if (message.startsWith("AUTH#")) {
                        sendQuietly(centralSide.join(), answer);
                    }
                });
                centralSide.complete(channel[0]);
            } catch (IOException ignored) {
                // El test cerró el socket del servidor.
            }
        });
    }

    private static void sendQuietly(FrameChannel channel, String message) {
        try {
            channel.send(message);
        } catch (IOException ignored) {
            // El test ha terminado.
        }
    }

    /** Lo que WM_Central le cuenta a la aplicación, en el orden en que llega. */
    private static final class RecordingEvents implements CentralEvents {

        final BlockingQueue<String> received = new LinkedBlockingQueue<>();

        @Override
        public void stateChanged(String state, String reason) {
            received.add(reason == null ? "state " + state : "state " + state + " " + reason);
        }

        @Override
        public void keyRevoked() {
            received.add("key revoked");
        }

        @Override
        public void messageNotUnderstood(String reason) {
            received.add("not understood: " + reason);
        }
    }
}
