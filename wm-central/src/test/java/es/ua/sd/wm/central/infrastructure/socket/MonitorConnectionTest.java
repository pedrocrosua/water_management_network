package es.ua.sd.wm.central.infrastructure.socket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import es.ua.sd.wm.central.application.CentralOrders;
import es.ua.sd.wm.central.application.StationRegistrations;
import es.ua.sd.wm.central.application.StationRegistry;
import es.ua.sd.wm.common.model.StationState;
import es.ua.sd.wm.common.protocol.FrameChannel;
import es.ua.sd.wm.common.security.MessageCipher;
import java.io.IOException;
import java.net.Socket;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Arranca el WM_Central real y conecta Monitores falsos a su servidor de sockets.
 * Cada test usa su propio id de estación para no afectar a los demás.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EmbeddedKafka(bootstrapServersProperty = "spring.kafka.bootstrap-servers")
// Se cierra Central al acabar: si no, sus hilos pueden seguir escribiendo en la base de datos
// temporal mientras JUnit la borra, y el borrado falla de vez en cuando.
@DirtiesContext
class MonitorConnectionTest {

    @TempDir
    static Path databaseFolder;

    @DynamicPropertySource
    static void useTemporaryDatabaseAndAnyFreePort(DynamicPropertyRegistry properties) {
        properties.add("db.path", () -> databaseFolder.resolve("test.db").toString());
        properties.add("socket.port", () -> 0);
    }

    @Autowired
    private StationSocketServer server;

    @Autowired
    private StationRegistry registry;

    @Autowired
    private StationRegistrations registrations;

    @Autowired
    private CentralOrders orders;

    @Test
    void registeredStationAuthenticatesAndReceivesItsKeyEncrypted() throws Exception {
        String authKey = register("WS-60");
        try (FakeMonitor monitor = new FakeMonitor()) {
            String answer = monitor.authenticate("WS-60", authKey);

            assertThat(answer).startsWith("AUTH_OK#WS-60#AVAILABLE#");
            assertThat(answer).doesNotContain(monitor.stationKey); // la clave no viaja en claro
            assertThat(stateOf("WS-60")).isEqualTo(StationState.AVAILABLE);
        }
    }

    @Test
    void unregisteredStationIsRejectedAndDisconnected() throws Exception {
        try (FakeMonitor monitor = new FakeMonitor()) {
            assertThat(monitor.authenticate("WS-61", MessageCipher.newKey()))
                    .isEqualTo("AUTH_KO#Station not registered");

            await().atMost(Duration.ofSeconds(2)).until(monitor::isClosed);
        }
    }

    @Test
    void proofEncryptedWithAnotherKeyIsRejected() throws Exception {
        register("WS-62");
        try (FakeMonitor monitor = new FakeMonitor()) {
            assertThat(monitor.authenticate("WS-62", MessageCipher.newKey()))
                    .isEqualTo("AUTH_KO#Invalid credentials");
        }
    }

    @Test
    void authWithoutProofIsRejected() throws Exception {
        try (FakeMonitor monitor = new FakeMonitor()) {
            monitor.sendInClear("AUTH#WS-63");

            assertThat(monitor.nextMessage()).isEqualTo("AUTH_KO#Invalid AUTH message");
        }
    }

    @Test
    void closingTheConnectionMarksTheStationDisconnected() throws Exception {
        String authKey = register("WS-64");
        FakeMonitor monitor = new FakeMonitor();
        monitor.authenticate("WS-64", authKey);

        monitor.close();

        await().atMost(Duration.ofSeconds(2)).until(() -> stateOf("WS-64") == StationState.DISCONNECTED);
    }

    @Test
    void silentMonitorIsDisconnectedAfterThreeSeconds() throws Exception {
        String authKey = register("WS-65");
        try (FakeMonitor monitor = new FakeMonitor()) {
            monitor.authenticate("WS-65", authKey);

            await().atLeast(Duration.ofMillis(2500)).atMost(Duration.ofSeconds(5))
                    .until(() -> stateOf("WS-65") == StationState.DISCONNECTED);
        }
    }

    @Test
    void encryptedHealthMessagesKeepTheStationConnected() throws Exception {
        String authKey = register("WS-66");
        try (FakeMonitor monitor = new FakeMonitor()) {
            monitor.authenticate("WS-66", authKey);

            for (int second = 0; second < 4; second++) {
                monitor.sendEncrypted("HEALTH#WS-66#OK");
                Thread.sleep(1000);
            }

            assertThat(stateOf("WS-66")).isEqualTo(StationState.AVAILABLE);
        }
    }

    @Test
    void messageInClearAfterAuthenticatingClosesTheConnection() throws Exception {
        String authKey = register("WS-67");
        try (FakeMonitor monitor = new FakeMonitor()) {
            monitor.authenticate("WS-67", authKey);

            monitor.sendInClear("HEALTH#WS-67#OK");

            await().atMost(Duration.ofSeconds(2)).until(monitor::isClosed);
        }
    }

    @Test
    void aMessageEncryptedWithAnotherKeyMarksTheStationUntilItAuthenticatesAgain() throws Exception {
        String authKey = register("WS-72");
        try (FakeMonitor monitor = new FakeMonitor()) {
            monitor.authenticate("WS-72", authKey);

            // Como si la clave hubiera cambiado solo en el extremo de la estación.
            monitor.sendInClear(MessageCipher.encrypt("HEALTH#WS-72#OK", MessageCipher.newKey()));

            await().atMost(Duration.ofSeconds(2)).until(monitor::isClosed);
            await().atMost(Duration.ofSeconds(2))
                    .until(() -> registry.find("WS-72").orElseThrow().unreadableMessages());
        }
        try (FakeMonitor monitor = new FakeMonitor()) {
            monitor.authenticate("WS-72", authKey); // al autenticarse recibe otra vez la clave buena

            await().atMost(Duration.ofSeconds(2))
                    .until(() -> !registry.find("WS-72").orElseThrow().unreadableMessages());
        }
    }

    @Test
    void anyMessageBeforeAuthClosesTheConnection() throws Exception {
        try (FakeMonitor monitor = new FakeMonitor()) {
            monitor.sendInClear("HEALTH#WS-54#OK");

            await().atMost(Duration.ofSeconds(2)).until(monitor::isClosed);
        }
    }

    @Test
    void reconnectingMonitorReplacesTheOldConnectionAndKeepsTheSameKey() throws Exception {
        String authKey = register("WS-68");
        try (FakeMonitor oldMonitor = new FakeMonitor(); FakeMonitor newMonitor = new FakeMonitor()) {
            oldMonitor.authenticate("WS-68", authKey);

            assertThat(newMonitor.authenticate("WS-68", authKey)).startsWith("AUTH_OK#WS-68#AVAILABLE#");
            assertThat(newMonitor.stationKey).isEqualTo(oldMonitor.stationKey);

            await().atMost(Duration.ofSeconds(2)).until(oldMonitor::isClosed);
            Thread.sleep(300);
            assertThat(stateOf("WS-68")).isEqualTo(StationState.AVAILABLE);
        }
    }

    @Test
    void leakAndLeakClearedAreAnsweredWithEncryptedState() throws Exception {
        String authKey = register("WS-69");
        try (FakeMonitor monitor = new FakeMonitor()) {
            monitor.authenticate("WS-69", authKey);

            monitor.sendEncrypted("LEAK#WS-69");
            assertThat(monitor.nextDecrypted()).isEqualTo("STATE#WS-69#LEAK");
            assertThat(stateOf("WS-69")).isEqualTo(StationState.LEAK);

            monitor.sendEncrypted("LEAK_CLEARED#WS-69");
            assertThat(monitor.nextDecrypted()).isEqualTo("STATE#WS-69#AVAILABLE");
        }
    }

    @Test
    void revokedKeyClosesTheConnectionAndLeavesTheStationOrangeUntilItAuthenticatesAgain() throws Exception {
        String authKey = register("WS-70");
        String oldKey;
        try (FakeMonitor monitor = new FakeMonitor()) {
            monitor.authenticate("WS-70", authKey);
            oldKey = monitor.stationKey;

            orders.revokeKey("WS-70");

            assertThat(monitor.nextDecrypted()).isEqualTo("STATE#WS-70#OUT_OF_SERVICE#KEY_REVOKED");
            assertThat(monitor.nextDecrypted()).isEqualTo("KEY_REVOKED");
            await().atMost(Duration.ofSeconds(2)).until(monitor::isClosed);
        }
        Thread.sleep(300);
        assertThat(stateOf("WS-70")).isEqualTo(StationState.OUT_OF_SERVICE);

        try (FakeMonitor again = new FakeMonitor()) {
            assertThat(again.authenticate("WS-70", authKey)).startsWith("AUTH_OK#WS-70#AVAILABLE#");
            assertThat(again.stationKey).isNotEqualTo(oldKey);
        }
    }

    @Test
    void unregisteringClosesTheConnectionAndTheStationIsDisconnected() throws Exception {
        String authKey = register("WS-71");
        try (FakeMonitor monitor = new FakeMonitor()) {
            monitor.authenticate("WS-71", authKey);

            registrations.unregister("WS-71", authKey, "127.0.0.1");

            await().atMost(Duration.ofSeconds(2)).until(monitor::isClosed);
            await().atMost(Duration.ofSeconds(2)).until(() -> stateOf("WS-71") == StationState.DISCONNECTED);
        }
    }

    /** Da de alta la estación, como lo haría WM_Registry, y devuelve su authKey. */
    private String register(String stationId) {
        String authKey = MessageCipher.newKey();
        registrations.register(stationId, "Park " + stationId, authKey, "127.0.0.1");
        return authKey;
    }

    private StationState stateOf(String stationId) {
        return registry.find(stationId).orElseThrow().state();
    }

    /** Hace de WM_WS_M: un socket real con el protocolo de tramas real. */
    private final class FakeMonitor implements AutoCloseable {

        private final BlockingQueue<String> received = new LinkedBlockingQueue<>();
        private final FrameChannel channel;
        private String stationKey;

        FakeMonitor() throws IOException {
            channel = new FrameChannel(new Socket("localhost", server.getPort()), received::add);
        }

        /** Envía AUTH con la prueba cifrada con authKey y devuelve la respuesta de WM_Central. */
        String authenticate(String stationId, String authKey) throws Exception {
            String proof = MessageCipher.encrypt(stationId + "#" + System.currentTimeMillis() + "#127.0.0.1", authKey);
            channel.send("AUTH#" + stationId + "#" + proof);
            String answer = nextMessage();
            if (answer != null && answer.startsWith("AUTH_OK#")) {
                stationKey = MessageCipher.decrypt(answer.split("#")[3], authKey);
            }
            return answer;
        }

        void sendInClear(String message) throws IOException {
            channel.send(message);
        }

        void sendEncrypted(String message) throws IOException {
            channel.send(MessageCipher.encrypt(message, stationKey));
        }

        String nextMessage() throws InterruptedException {
            return received.poll(3, TimeUnit.SECONDS);
        }

        String nextDecrypted() throws InterruptedException {
            String text = nextMessage();
            return text == null ? null : MessageCipher.decrypt(text, stationKey);
        }

        boolean isClosed() {
            return channel.isClosed();
        }

        @Override
        public void close() {
            channel.close();
        }
    }
}
