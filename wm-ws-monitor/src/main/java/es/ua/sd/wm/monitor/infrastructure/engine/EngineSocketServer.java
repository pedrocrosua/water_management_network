package es.ua.sd.wm.monitor.infrastructure.engine;

import es.ua.sd.wm.monitor.application.port.in.EngineEvents;
import es.ua.sd.wm.monitor.application.port.out.EngineLink;
import es.ua.sd.wm.monitor.domain.StationIdentity;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Espera a que se conecte el WM_WS_E de la estación. Una estación tiene un solo Engine: si uno
 * nuevo dice HELLO, sustituye a la conexión anterior (por ejemplo, tras reiniciar el Engine).
 * También le pasa al Engine la clave de cifrado de la estación (mensajes KEY y KEY_REVOKED).
 */
public class EngineSocketServer implements EngineLink {

    private static final Logger log = LoggerFactory.getLogger(EngineSocketServer.class);

    private final int port;
    private final StationIdentity station;
    private final Duration pingInterval;
    private EngineEvents events;
    private ServerSocket serverSocket;
    private EngineSession currentEngine;
    private volatile boolean running;
    // La clave de la estación, para dársela también a un Engine que se conecte más tarde.
    private volatile String stationKey;

    public EngineSocketServer(int port, StationIdentity station, Duration pingInterval) {
        this.port = port;
        this.station = station;
        this.pingInterval = pingInterval;
    }

    /** Empieza a escuchar al Engine. events recibe sus respuestas y se entera de si se pierde. */
    public void start(EngineEvents events) throws IOException {
        this.events = events;
        serverSocket = new ServerSocket(port);
        running = true;
        Thread.ofPlatform().name("engine-accept").start(this::acceptEngines);
        log.info("Waiting for the Engine on port {}", getPort());
    }

    /** El puerto real; útil al arrancar con el puerto 0 (cualquiera libre), como hacen los tests. */
    public int getPort() {
        return serverSocket.getLocalPort();
    }

    public void stop() {
        running = false;
        if (serverSocket == null) {
            return; // nunca llegó a arrancar
        }
        try {
            serverSocket.close();
        } catch (IOException ignored) {
            // Se está apagando de todos modos.
        }
        EngineSession engine = replaceCurrentEngine(null); // quita la sesión actual para cerrarla
        if (engine != null) {
            engine.close();
        }
    }

    @Override
    public void sendKey(String key) {
        stationKey = key;
        EngineSession engine = currentEngine();
        if (engine != null) {
            engine.sendKey(key);
        }
    }

    @Override
    public void revokeKey() {
        stationKey = null;
        EngineSession engine = currentEngine();
        if (engine != null) {
            engine.revokeKey();
        }
    }

    /** La clave que tiene que recibir un Engine nuevo, o null si todavía no hay. */
    String currentKey() {
        return stationKey;
    }

    /** Lo llama una sesión tras el HELLO. Devuelve la sesión a la que sustituye, si había una. */
    synchronized EngineSession replaceCurrentEngine(EngineSession newEngine) {
        EngineSession previous = currentEngine;
        currentEngine = newEngine;
        return previous;
    }

    /** True solo para la sesión que sigue siendo el Engine de la estación, que entonces se olvida. */
    synchronized boolean removeIfCurrent(EngineSession engine) {
        if (currentEngine != engine) {
            return false;
        }
        currentEngine = null;
        return true;
    }

    private synchronized EngineSession currentEngine() {
        return currentEngine;
    }

    private void acceptEngines() {
        while (running) {
            try {
                Socket socket = serverSocket.accept();
                // No se guarda: la sesión vive en los hilos de su FrameChannel y, tras el HELLO,
                // queda como currentEngine.
                new EngineSession(socket, station, events, this, pingInterval);
            } catch (IOException failed) {
                if (running) {
                    log.warn("Could not accept an Engine connection: {}", failed.getMessage());
                }
            }
        }
    }
}
