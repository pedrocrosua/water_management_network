package es.ua.sd.wm.monitor.application;

import es.ua.sd.wm.common.security.MessageCipher;
import es.ua.sd.wm.monitor.application.port.in.CentralEvents;
import es.ua.sd.wm.monitor.application.port.in.EngineEvents;
import es.ua.sd.wm.monitor.application.port.out.CentralConnection;
import es.ua.sd.wm.monitor.application.port.out.CentralConnection.AuthOk;
import es.ua.sd.wm.monitor.application.port.out.CentralConnection.AuthenticationRejectedException;
import es.ua.sd.wm.monitor.application.port.out.CredentialStore;
import es.ua.sd.wm.monitor.application.port.out.EngineLink;
import es.ua.sd.wm.monitor.domain.StationIdentity;
import java.io.IOException;
import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Mantiene la estación autenticada en WM_Central: conecta, demuestra quién es con su authKey y
 * cada segundo avisa de que sigue viva. Si se pierde la conexión, lo vuelve a intentar.
 *
 * <p>Solo se conecta si la estación está registrada (tiene authKey) y se ha pedido: al arrancar,
 * si ya estaba registrada, o con la opción "autenticarse" del menú. Si WM_Central la rechaza o
 * le revoca la clave, deja de intentarlo hasta que se vuelva a pedir. La clave de cifrado que
 * entrega WM_Central se le pasa al Engine.
 *
 * <p>También vigila al Engine: una respuesta KO o un Engine callado es un LEAK para WM_Central,
 * y una respuesta OK posterior lo resuelve. Solo se informa de los cambios.
 *
 * <p>Hilos: {@link #run()} va en el hilo principal; el menú, los avisos del Engine y los de
 * WM_Central llegan por otros hilos. Por eso lo compartido se toca en métodos synchronized.
 */
public class StationMonitor implements EngineEvents, CentralEvents {

    private static final Logger log = LoggerFactory.getLogger(StationMonitor.class);

    private final StationIdentity station;
    private final CentralConnection central;
    private final CredentialStore credentials;
    private final EngineLink engine;
    private final Duration healthInterval;
    private final Duration retryDelay;
    private volatile boolean running = true;
    private boolean leaking;
    // true mientras haya que estar conectado a WM_Central.
    private boolean connectionWanted;
    // Lo último que se sabe, para la opción "estado" del menú.
    private volatile String lastState = "DISCONNECTED";
    private volatile String lastReason;
    private volatile String keyFingerprint;

    public StationMonitor(StationIdentity station, CentralConnection central, CredentialStore credentials,
                          EngineLink engine, Duration healthInterval, Duration retryDelay) {
        this.station = station;
        this.central = central;
        this.credentials = credentials;
        this.engine = engine;
        this.healthInterval = healthInterval;
        this.retryDelay = retryDelay;
    }

    /** Se ejecuta en el hilo principal hasta que se llama a {@link #stop()}. */
    public void run() throws InterruptedException {
        if (credentials.loadAuthKey().isPresent()) {
            authenticate(); // como en la Release 1: si ya está registrada, se autentica al arrancar
        } else {
            log.warn(">>> Station {} is not registered: choose 1 to sign up and then 3 to authenticate", station.id());
        }
        while (running) {
            waitUntilConnectionWanted();
            if (!running) {
                return;
            }
            try {
                connectAndReportHealth();
            } catch (AuthenticationRejectedException rejected) {
                log.error(">>> {}", rejectionText(rejected.getMessage()));
                stopConnecting();
            } catch (IOException lost) {
                if (isConnectionWanted()) {
                    log.warn("Imposible conectar con WM_Central ({}). Retrying in {} s",
                            lost.getMessage(), retryDelay.toSeconds());
                    Thread.sleep(retryDelay);
                }
            } finally {
                central.close();
            }
        }
    }

    /** Opción "autenticarse" del menú. Devuelve el texto para el usuario. */
    public synchronized String authenticate() {
        if (credentials.loadAuthKey().isEmpty()) {
            return "The station is not registered: choose 1 to sign up first";
        }
        if (connectionWanted) {
            return central.isOpen() ? "Already authenticated in WM_Central" : "Already trying to connect to WM_Central";
        }
        connectionWanted = true;
        notifyAll(); // despierta a run()
        return "Authenticating in WM_Central...";
    }

    /** Se desconecta de WM_Central y no vuelve a intentarlo hasta que se pida (antes de la baja). */
    public void disconnect() {
        stopConnecting();
        central.close();
    }

    /** La estación se ha dado de baja: el Engine olvida la clave. */
    public void forgetKey() {
        keyFingerprint = null;
        engine.revokeKey();
    }

    /** Opción "estado" del menú. */
    public synchronized String status() {
        String registered = credentials.loadAuthKey().isPresent() ? "yes" : "no";
        String centralText = central.isOpen() ? "connected, " + stateText(lastState, lastReason) : "not connected";
        String key = keyFingerprint == null ? "none" : "fingerprint " + keyFingerprint;
        return "Station " + station.id() + " (" + station.location() + ")\n"
                + "  Registered in WM_Registry: " + registered + "\n"
                + "  WM_Central: " + centralText + "\n"
                + "  Encryption key: " + key + "\n"
                + "  Engine: " + (leaking ? "LEAK" : "OK");
    }

    @Override
    public void stateChanged(String state, String reason) {
        lastState = state;
        lastReason = reason;
        log.info(">>> Station {} is now {}: {}", station.id(), state, stateText(state, reason));
    }

    /** WM_Central ha revocado la clave: no se vuelve a conectar solo y el Engine la olvida. */
    @Override
    public void keyRevoked() {
        stopConnecting();
        forgetKey();
        log.warn(">>> WM_Central revoked the key of station {}: choose 3 to authenticate again", station.id());
    }

    /** WM_Central envía algo que la estación no entiende: la conexión se cierra y se vuelve a intentar. */
    @Override
    public void messageNotUnderstood(String reason) {
        log.error(">>> Messages from WM_Central cannot be understood ({}): the connection is closed and retried",
                reason);
    }

    @Override
    public synchronized void engineAnswered(boolean healthy) {
        if (healthy && leaking) {
            leaking = false;
            log.info(">>> Engine of station {} works again", station.id());
            tellCentral("LEAK_CLEARED", central::reportLeakCleared);
        } else if (!healthy && !leaking) {
            startLeak("the Engine reports a fault");
        }
    }

    @Override
    public synchronized void engineLost() {
        if (!leaking) {
            startLeak("the Engine stopped answering");
        }
    }

    public synchronized void stop() {
        running = false;
        notifyAll(); // por si run() está esperando
        central.close();
    }

    private void connectAndReportHealth() throws IOException, InterruptedException {
        Optional<String> authKey = credentials.loadAuthKey();
        if (authKey.isEmpty()) {
            throw new IOException("the station has no credentials");
        }
        AuthOk welcome = central.connect(station, authKey.get(), this);
        keyFingerprint = MessageCipher.fingerprint(welcome.stationKey());
        engine.sendKey(welcome.stationKey()); // el Engine la necesita para cifrar sus mensajes
        log.info(">>> Station {} authenticated in WM_Central (key fingerprint {})", station.id(), keyFingerprint);
        stateChanged(welcome.state(), welcome.reason());
        reportLeakAgainIfStillLeaking();
        while (running && central.isOpen()) {
            central.sendHealth();
            Thread.sleep(healthInterval);
        }
        if (running) {
            throw new IOException("connection closed");
        }
    }

    private synchronized void waitUntilConnectionWanted() throws InterruptedException {
        while (running && !connectionWanted) {
            wait();
        }
    }

    private synchronized boolean isConnectionWanted() {
        return connectionWanted;
    }

    private synchronized void stopConnecting() {
        connectionWanted = false;
    }

    /** Se llama siempre desde un método synchronized. */
    private void startLeak(String reason) {
        leaking = true;
        log.warn(">>> LEAK in station {}: {}", station.id(), reason);
        tellCentral("LEAK", central::reportLeak);
    }

    /** WM_Central pone como disponible la estación que se conecta: si sigue la fuga, se vuelve a avisar. */
    private synchronized void reportLeakAgainIfStillLeaking() {
        if (leaking) {
            tellCentral("LEAK", central::reportLeak);
        }
    }

    private void tellCentral(String what, CentralMessage message) {
        if (!central.isOpen()) {
            log.warn("WM_Central is not connected; {} not sent (a LEAK still active is sent again after reconnecting)", what);
            return;
        }
        try {
            message.send();
        } catch (IOException failed) {
            log.warn("Could not send {} to WM_Central: {}", what, failed.getMessage());
        }
    }

    /** El color y el texto que muestra el panel de WM_Central para cada estado, con el motivo del naranja. */
    /** Qué hacer cuando WM_Central rechaza la autenticación (el motivo llega en AUTH_KO). */
    static String rejectionText(String reason) {
        // El mismo texto que envía WM_Central cuando las credenciales han caducado.
        if ("Expired credentials".equals(reason)) {
            return "The credentials from WM_Registry have expired: choose 2 to sign off, 1 to sign up again"
                    + " and 3 to authenticate";
        }
        return reason + ". Choose 3 to try again";
    }

    static String stateText(String state, String reason) {
        String text = switch (state) {
            case "AVAILABLE" -> "VERDE - Disponible";
            case "IRRIGATING" -> "VERDE - Regando";
            case "LEAK" -> "ROJO - Fuga";
            case "OUT_OF_SERVICE" -> "NARANJA - Fuera de Servicio";
            case "DISCONNECTED" -> "GRIS - Desconectada";
            default -> state; // un estado nuevo se muestra tal cual
        };
        if (reason == null) {
            return text;
        }
        return switch (reason) {
            case "WEATHER" -> text + " (alerta meteorológica: no se riega hasta que mejore el tiempo)";
            case "BLOCKED" -> text + " (bloqueada)";
            case "KEY_REVOKED" -> text + " (clave revocada)";
            default -> text + " (" + reason + ")";
        };
    }

    /** Un mensaje para WM_Central cuyo envío puede fallar. */
    private interface CentralMessage {
        void send() throws IOException;
    }
}
