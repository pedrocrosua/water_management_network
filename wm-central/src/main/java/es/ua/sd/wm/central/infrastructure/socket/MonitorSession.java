package es.ua.sd.wm.central.infrastructure.socket;

import es.ua.sd.wm.central.application.AuditLog;
import es.ua.sd.wm.central.application.AuthenticationResult;
import es.ua.sd.wm.central.application.IrrigationService;
import es.ua.sd.wm.central.application.StationAuthenticator;
import es.ua.sd.wm.central.application.StationRegistry;
import es.ua.sd.wm.central.domain.AuditAction;
import es.ua.sd.wm.central.domain.Station;
import es.ua.sd.wm.common.protocol.FrameChannel;
import es.ua.sd.wm.common.protocol.MessageType;
import es.ua.sd.wm.common.protocol.SocketMessage;
import es.ua.sd.wm.common.security.DecryptionException;
import es.ua.sd.wm.common.security.MessageCipher;
import es.ua.sd.wm.common.validation.Validator;
import java.io.IOException;
import java.net.Socket;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Conversación con un WM_WS_M conectado.
 *
 * <p>El primer mensaje tiene que ser AUTH, en claro, con la prueba de que la estación tiene su
 * authKey. Si la prueba es buena, WM_Central responde AUTH_OK con la clave de cifrado de la
 * estación (cifrada con la authKey). Desde ese momento todos los mensajes, en los dos sentidos,
 * van cifrados con esa clave; uno que no se pueda descifrar cierra la conexión.
 *
 * <p>Después el Monitor envía HEALTH cada segundo; si no llega nada durante un rato, el timeout
 * de lectura del socket cierra la sesión. LEAK y LEAK_CLEARED siempre se refieren a la estación
 * que se autenticó en esta conexión.
 *
 * <p>Los mensajes llegan por el hilo de entrega de FrameChannel. Si un mensaje no se puede
 * leer, se lanza una excepción y FrameChannel cierra la conexión.
 */
final class MonitorSession {

    private static final Logger log = LoggerFactory.getLogger(MonitorSession.class);

    private final StationRegistry registry;
    private final IrrigationService irrigations;
    private final MonitorSessions sessions;
    private final StationAuthenticator authenticator;
    private final AuditLog audit;
    private final String remoteAddress;
    // Solo la IP, para la auditoría.
    private final String remoteIp;
    // Las respuestas salen de una en una, en orden, desde un hilo propio: quien llama
    // (por ejemplo, el listener de Kafka a través de sendState) no espera al ACK.
    private final ExecutorService outbox = Executors.newSingleThreadExecutor();
    // FrameChannel empieza a leer en su constructor: puede llegar un mensaje antes de guardarlo.
    // Las respuestas esperan a este future.
    private final CompletableFuture<FrameChannel> channelReady = new CompletableFuture<>();
    // Los escribe el hilo de los mensajes; sendState los lee desde otros hilos.
    private volatile String claimedStationId;
    private volatile String stationKey;
    private volatile boolean authenticated;

    MonitorSession(Socket socket, StationRegistry registry, IrrigationService irrigations,
                   MonitorSessions sessions, StationAuthenticator authenticator, AuditLog audit) throws IOException {
        this.registry = registry;
        this.irrigations = irrigations;
        this.sessions = sessions;
        this.authenticator = authenticator;
        this.audit = audit;
        this.remoteAddress = socket.getRemoteSocketAddress().toString();
        this.remoteIp = socket.getInetAddress().getHostAddress();
        channelReady.complete(new FrameChannel(socket, this::handle, this::onClosed));
        log.info("Monitor connected from {}", remoteAddress);
    }

    void sendState(Station station) {
        if (authenticated) {
            replyEncrypted(withReason(station, MessageType.STATE, station.id(), station.state().name()));
        }
    }

    /**
     * El mensaje con el motivo del naranja al final (BLOCKED, KEY_REVOKED o WEATHER), si lo hay:
     * así el Monitor puede mostrar, por ejemplo, que no riega por una alerta del clima.
     */
    private static SocketMessage withReason(Station station, MessageType type, String... fields) {
        String reason = station.outOfServiceReason();
        if (reason == null) {
            return SocketMessage.of(type, fields);
        }
        String[] withReason = Arrays.copyOf(fields, fields.length + 1);
        withReason[fields.length] = reason;
        return SocketMessage.of(type, withReason);
    }

    /**
     * Se ha revocado la clave: se avisa al Monitor con KEY_REVOKED (cifrado todavía con la clave
     * vieja, que es la que tiene) y después se cierra la conexión.
     */
    void revokeKey() {
        if (authenticated) {
            replyEncrypted(SocketMessage.of(MessageType.KEY_REVOKED));
        }
        closeAfterReplies();
    }

    void close() {
        channelReady.join().close();
    }

    private void handle(String text) {
        if (authenticated) {
            handleEncrypted(text);
        } else {
            handleBeforeAuthentication(text);
        }
    }

    /** Antes de autenticarse solo vale AUTH, que es el único mensaje del Monitor que va en claro. */
    private void handleBeforeAuthentication(String text) {
        SocketMessage message = SocketMessage.parse(text);
        if (message.type() != MessageType.AUTH) {
            log.warn("{} sent {} before authenticating; closing", remoteAddress, message.type());
            close();
            return;
        }
        authenticate(message);
    }

    private void handleEncrypted(String text) {
        SocketMessage message;
        try {
            message = SocketMessage.parse(MessageCipher.decrypt(text, stationKey));
        } catch (DecryptionException | IllegalArgumentException invalid) {
            // Un mensaje en claro, cifrado con otra clave o modificado por el camino: no es de la estación.
            log.warn("Message from {} ({}) cannot be decrypted: {}. Closing", claimedStationId, remoteAddress,
                    invalid.getMessage());
            audit.record(claimedStationId, remoteIp, AuditAction.DECRYPT_FAILED,
                    "Mensaje que no se puede descifrar con la clave de la estación; se cierra la conexión");
            registry.messagesNotUnderstood(claimedStationId); // el panel lo muestra en su tarjeta
            close();
            return;
        }
        switch (message.type()) {
            case HEALTH -> log.debug("HEALTH from {}", claimedStationId);
            case LEAK -> {
                log.warn("{} reports a LEAK", claimedStationId);
                audit.record(claimedStationId, remoteIp, AuditAction.LEAK, "El Monitor avisa de una fuga");
                // Pasa por IrrigationService porque, además de poner la estación en LEAK, corta su riego.
                irrigations.leakReported(claimedStationId);
            }
            case LEAK_CLEARED -> {
                log.info("{} reports the leak is fixed", claimedStationId);
                audit.record(claimedStationId, remoteIp, AuditAction.LEAK_CLEARED, "Fuga reparada");
                registry.clearLeak(claimedStationId);
            }
            default -> log.warn("Unexpected message from {}: {}", claimedStationId, message);
        }
    }

    private void authenticate(SocketMessage message) {
        String stationId;
        String proof;
        try {
            stationId = message.field(0);
            proof = message.field(1);
            Validator.requireNonEmpty(stationId, "Station id");
            Validator.requireNonEmpty(proof, "Proof");
        } catch (IllegalArgumentException invalid) {
            log.warn("Rejected AUTH from {}: {}", remoteAddress, invalid.getMessage());
            rejectAndClose("Invalid AUTH message");
            return;
        }
        AuthenticationResult result = authenticator.authenticate(stationId, proof, remoteIp);
        if (!result.accepted()) {
            log.warn("Rejected AUTH of {} from {}: {}", stationId, remoteAddress, result.reason());
            rejectAndClose(result.reason());
            return;
        }
        stationKey = result.stationKey();
        // Primero se registra esta sesión y después se cierra la anterior: así la anterior ya no
        // es la actual y, al cerrarse, no desconecta la estación.
        claimedStationId = stationId;
        MonitorSession previous = sessions.register(stationId, this);
        if (previous != null) {
            log.info("{} reconnected; closing its previous session", stationId);
            previous.close();
        }
        Station station = irrigations.monitorConnected(stationId);
        // AUTH_OK va en claro (la estación aún no tiene su clave); la clave viaja cifrada con la authKey.
        replyInClear(withReason(station, MessageType.AUTH_OK, station.id(), station.state().name(),
                result.encryptedStationKey()));
        // Después de AUTH_OK: así se descarta el STATE que publica connect(), y el Monitor
        // recibe primero AUTH_OK y una sola vez.
        authenticated = true;
        log.info("{} authenticated from {} -> {}", stationId, remoteAddress, station.state());
    }

    /** AUTH_KO y se cierra: cada nuevo intento necesita una conexión nueva. */
    private void rejectAndClose(String reason) {
        replyInClear(SocketMessage.of(MessageType.AUTH_KO, reason));
        closeAfterReplies();
    }

    private void onClosed() {
        outbox.shutdown();
        String stationId = claimedStationId;
        if (stationId != null && sessions.removeIfCurrent(stationId, this)) {
            irrigations.monitorDisconnected(stationId);
            log.info("{} disconnected", stationId);
        } else {
            log.info("Connection from {} closed", remoteAddress);
        }
    }

    /** AUTH_OK y AUTH_KO van en claro: la estación todavía no tiene su clave. */
    private void replyInClear(SocketMessage message) {
        queue(message.type(), message.format());
    }

    /** El resto va cifrado. Se cifra ya, con la clave de este momento, aunque se envíe después. */
    private void replyEncrypted(SocketMessage message) {
        queue(message.type(), MessageCipher.encrypt(message.format(), stationKey));
    }

    private void queue(MessageType type, String text) {
        try {
            outbox.execute(() -> send(type, text));
        } catch (RejectedExecutionException sessionAlreadyClosed) {
            // Nada que hacer: el Monitor ya no está.
        }
    }

    /** Cierra la conexión cuando ya han salido las respuestas pendientes. */
    private void closeAfterReplies() {
        try {
            outbox.execute(this::close);
        } catch (RejectedExecutionException sessionAlreadyClosed) {
            close();
        }
    }

    private void send(MessageType type, String text) {
        try {
            channelReady.join().send(text);
        } catch (IOException failed) {
            // FrameChannel se cierra solo al fallar, y eso llama a onClosed().
            log.warn("Could not send {} to {}: {}", type, claimedStationId, failed.getMessage());
        }
    }
}
