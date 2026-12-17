package es.ua.sd.wm.monitor.infrastructure.central;

import es.ua.sd.wm.common.protocol.FrameChannel;
import es.ua.sd.wm.common.protocol.MessageType;
import es.ua.sd.wm.common.protocol.SocketMessage;
import es.ua.sd.wm.common.security.DecryptionException;
import es.ua.sd.wm.common.security.MessageCipher;
import es.ua.sd.wm.monitor.application.port.in.CentralEvents;
import es.ua.sd.wm.monitor.application.port.out.CentralConnection;
import es.ua.sd.wm.monitor.domain.StationIdentity;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Habla con WM_Central por un socket, con el protocolo de tramas.
 *
 * <p>Solo van en claro AUTH y su respuesta. Después todo va cifrado con la clave de la estación
 * (AES-256-GCM, en Base64). Un mensaje que no se pueda descifrar cierra la conexión.
 */
public class SocketCentralConnection implements CentralConnection {

    private static final int CONNECT_TIMEOUT_MILLIS = 3000;
    private static final int AUTH_ANSWER_TIMEOUT_SECONDS = 5;

    private final String host;
    private final int port;
    // IP que la estación declara en su AUTH, para la auditoría de WM_Central. Vacía: la de la conexión.
    private final String declaredIp;
    // El hilo de entrega de FrameChannel deja aquí AUTH_OK o AUTH_KO; connect() los espera.
    private final BlockingQueue<SocketMessage> authAnswers = new LinkedBlockingQueue<>();
    private volatile FrameChannel channel;
    private volatile StationIdentity station;
    private volatile CentralEvents events;
    private volatile String authKey;
    // La clave de cifrado de la estación; null hasta recibir AUTH_OK.
    private volatile String stationKey;

    public SocketCentralConnection(String host, int port, String declaredIp) {
        this.host = host;
        this.port = port;
        this.declaredIp = declaredIp == null ? "" : declaredIp.trim();
    }

    @Override
    public AuthOk connect(StationIdentity station, String authKey, CentralEvents events) throws IOException {
        this.station = station;
        this.events = events;
        this.authKey = authKey;
        this.stationKey = null;
        authAnswers.clear();
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MILLIS);
        // Sin timeout de lectura: Central solo escribe cuando algo cambia, así que el silencio es
        // normal. Si Central se cae, lo detecta el envío de HEALTH, que se queda sin ACK.
        channel = new FrameChannel(socket, this::handle);
        String ip = declaredIp.isEmpty() ? socket.getLocalAddress().getHostAddress() : declaredIp;
        // La prueba demuestra que la estación tiene su authKey sin enviarla; la hora impide reutilizarla.
        String proof = MessageCipher.encrypt(station.id() + "#" + System.currentTimeMillis() + "#" + ip, authKey);
        channel.send(SocketMessage.of(MessageType.AUTH, station.id(), proof).format());
        SocketMessage answer = waitForAuthAnswer();
        if (answer.type() == MessageType.AUTH_KO) {
            throw new AuthenticationRejectedException(answer.field(0));
        }
        return new AuthOk(answer.field(1), answer.fieldOrNull(3), stationKey);
    }

    @Override
    public void sendHealth() throws IOException {
        sendEncrypted(SocketMessage.of(MessageType.HEALTH, station.id(), "OK"));
    }

    @Override
    public void reportLeak() throws IOException {
        sendEncrypted(SocketMessage.of(MessageType.LEAK, station.id()));
    }

    @Override
    public void reportLeakCleared() throws IOException {
        sendEncrypted(SocketMessage.of(MessageType.LEAK_CLEARED, station.id()));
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

    private void sendEncrypted(SocketMessage message) throws IOException {
        String key = stationKey;
        if (key == null) {
            throw new IOException("not authenticated in WM_Central");
        }
        channel.send(MessageCipher.encrypt(message.format(), key));
    }

    /**
     * Lanzar aquí hace que FrameChannel cierre la conexión. Si el mensaje no se entiende, antes se
     * avisa a la aplicación, para que la estación muestre por qué.
     */
    private void handle(String text) {
        try {
            // El Base64 nunca lleva '#': un mensaje con '#' va en claro.
            if (text.contains(SocketMessage.SEPARATOR)) {
                handleInClear(SocketMessage.parse(text));
            } else {
                handleEncrypted(text);
            }
        } catch (IllegalArgumentException | DecryptionException notUnderstood) {
            events.messageNotUnderstood(notUnderstood.getMessage());
            throw notUnderstood;
        }
    }

    /** Solo AUTH_OK y AUTH_KO van en claro, y solo como respuesta al AUTH. */
    private void handleInClear(SocketMessage message) {
        boolean authAnswer = message.type() == MessageType.AUTH_OK || message.type() == MessageType.AUTH_KO;
        if (!authAnswer || stationKey != null) {
            throw new IllegalArgumentException("Unexpected message in clear from WM_Central: " + message.type());
        }
        if (message.type() == MessageType.AUTH_OK) {
            try {
                // Se descifra aquí, antes de leer el siguiente mensaje, que ya llegará cifrado con ella.
                stationKey = MessageCipher.decrypt(message.field(2), authKey);
            } catch (DecryptionException notFromOurCentral) {
                // Solo el WM_Central de verdad conoce la authKey: así la estación también lo autentica a él.
                authAnswers.add(SocketMessage.of(MessageType.AUTH_KO, "Cannot decrypt the key sent by WM_Central"));
                return;
            }
        }
        authAnswers.add(message);
    }

    private void handleEncrypted(String text) {
        String key = stationKey;
        if (key == null) {
            throw new IllegalArgumentException("Encrypted message from WM_Central before AUTH_OK");
        }
        SocketMessage message = SocketMessage.parse(MessageCipher.decrypt(text, key));
        switch (message.type()) {
            case STATE -> events.stateChanged(message.field(1), message.fieldOrNull(2));
            case KEY_REVOKED -> events.keyRevoked();
            default -> throw new IllegalArgumentException("Unexpected message from WM_Central: " + message.type());
        }
    }

    private SocketMessage waitForAuthAnswer() throws IOException {
        try {
            SocketMessage answer = authAnswers.poll(AUTH_ANSWER_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (answer == null) {
                throw new IOException("WM_Central did not answer the AUTH message");
            }
            return answer;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for WM_Central", interrupted);
        }
    }
}
