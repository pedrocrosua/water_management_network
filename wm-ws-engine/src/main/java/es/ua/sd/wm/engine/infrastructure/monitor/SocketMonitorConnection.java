package es.ua.sd.wm.engine.infrastructure.monitor;

import es.ua.sd.wm.common.protocol.FrameChannel;
import es.ua.sd.wm.common.protocol.MessageType;
import es.ua.sd.wm.common.protocol.SocketMessage;
import es.ua.sd.wm.common.security.MessageCipher;
import es.ua.sd.wm.engine.application.EncryptionKey;
import es.ua.sd.wm.engine.application.port.out.MonitorConnection;
import es.ua.sd.wm.engine.domain.LeakSensor;
import es.ua.sd.wm.engine.domain.StationIdentity;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Habla con el WM_WS_M de la estación por un socket, con el protocolo de tramas. */
public class SocketMonitorConnection implements MonitorConnection {

    private static final Logger log = LoggerFactory.getLogger(SocketMonitorConnection.class);

    private static final int CONNECT_TIMEOUT_MILLIS = 3000;
    private static final int ID_ANSWER_TIMEOUT_SECONDS = 5;
    // El Monitor envía un PING cada segundo: tres segundos de silencio significan que se ha ido
    // (la misma regla de tres PING que aplica el Monitor).
    private static final int SILENCE_TIMEOUT_MILLIS = 3000;

    private final String host;
    private final int port;
    private final LeakSensor sensor;
    private final EncryptionKey key;
    // Qué hacer al recibir la clave: enviar lo que quedó pendiente de un riego interrumpido.
    private final Runnable onKeyReceived;
    // Qué hacer si WM_Central revoca la clave: cerrar la válvula si estaba regando.
    private final Runnable onKeyRevoked;
    // El hilo de entrega de FrameChannel deja aquí el ID; connect() lo espera.
    private final BlockingQueue<SocketMessage> idAnswers = new LinkedBlockingQueue<>();

    private volatile FrameChannel channel;

    public SocketMonitorConnection(String host, int port, LeakSensor sensor, EncryptionKey key,
                                   Runnable onKeyReceived, Runnable onKeyRevoked) {
        this.host = host;
        this.port = port;
        this.sensor = sensor;
        this.key = key;
        this.onKeyReceived = onKeyReceived;
        this.onKeyRevoked = onKeyRevoked;
    }

    @Override
    public StationIdentity connect() throws IOException {
        idAnswers.clear();
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MILLIS);
        socket.setSoTimeout(SILENCE_TIMEOUT_MILLIS);
        channel = new FrameChannel(socket, this::handle);

        channel.send(SocketMessage.of(MessageType.HELLO).format());
        SocketMessage answer = waitForIdAnswer();
        return new StationIdentity(answer.field(0), answer.field(1));
    }

    @Override
    public boolean isOpen() {
        FrameChannel current = channel;
        return current != null && !current.isClosed();
    }

    @Override
    public void close() {
        FrameChannel current = channel;
        if (current != null) {
            current.close();
        }
    }

    private void handle(String text) {
        SocketMessage message = SocketMessage.parse(text);
        switch (message.type()) {
            case ID -> idAnswers.add(message);
            case PING -> answerPing(message.field(0));
            case KEY -> {
                key.set(message.field(0));
                log.info(">>> Encryption key received from WM_WS_M (fingerprint {})",
                        MessageCipher.fingerprint(message.field(0)));
                onKeyReceived.run();
            }
            case KEY_REVOKED -> {
                onKeyRevoked.run(); // primero se cierra la válvula, que aún puede avisar con la clave
                key.forget();
                log.warn(">>> WM_Central revoked the encryption key: no irrigation until the station authenticates again");
            }
            // Lanzar aquí hace que FrameChannel cierre la conexión.
            default -> throw new IllegalArgumentException("Unexpected message from WM_WS_M: " + text);
        }
    }

    /** PONG lleva el mismo número de secuencia, y KO mientras el sensor detecte una fuga. */
    private void answerPing(String sequence) {
        String status = sensor.isLeaking() ? "KO" : "OK";
        try {
            channel.send(SocketMessage.of(MessageType.PONG, sequence, status).format());
        } catch (IOException failed) {
            // FrameChannel se cierra solo al fallar; MonitorLink lo detecta y vuelve a conectar.
        }
    }

    private SocketMessage waitForIdAnswer() throws IOException {
        try {
            SocketMessage answer = idAnswers.poll(ID_ANSWER_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (answer == null) {
                throw new IOException("WM_WS_M did not answer HELLO");
            }
            return answer;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for WM_WS_M", interrupted);
        }
    }
}
