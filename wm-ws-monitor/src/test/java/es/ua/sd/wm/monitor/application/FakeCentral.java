package es.ua.sd.wm.monitor.application;

import es.ua.sd.wm.monitor.application.port.in.CentralEvents;
import es.ua.sd.wm.monitor.application.port.out.CentralConnection;
import es.ua.sd.wm.monitor.domain.StationIdentity;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/** Un WM_Central en memoria: cuenta conexiones y HEALTH, y puede fallar o rechazar a propósito. */
class FakeCentral implements CentralConnection {

    static final String STATION_KEY = "station-key-from-central";

    final AtomicInteger connections = new AtomicInteger();
    final AtomicInteger healthMessages = new AtomicInteger();
    final List<String> reports = new CopyOnWriteArrayList<>();
    volatile int failedAttemptsBeforeAnswering;
    volatile int closeAfterHealthMessages = Integer.MAX_VALUE;
    volatile boolean rejectStation;
    volatile String lastAuthKey;
    private volatile boolean open;
    private int healthOnThisConnection;

    @Override
    public AuthOk connect(StationIdentity station, String authKey, CentralEvents events) throws IOException {
        int attempt = connections.incrementAndGet();
        lastAuthKey = authKey;
        if (rejectStation) {
            throw new AuthenticationRejectedException("Station not registered");
        }
        if (attempt <= failedAttemptsBeforeAnswering) {
            throw new IOException("Connection refused");
        }
        open = true;
        healthOnThisConnection = 0;
        return new AuthOk("AVAILABLE", null, STATION_KEY);
    }

    @Override
    public void sendHealth() {
        healthMessages.incrementAndGet();
        if (++healthOnThisConnection >= closeAfterHealthMessages) {
            open = false;
        }
    }

    @Override
    public void reportLeak() {
        reports.add("LEAK");
    }

    @Override
    public void reportLeakCleared() {
        reports.add("LEAK_CLEARED");
    }

    @Override
    public boolean isOpen() {
        return open;
    }

    @Override
    public void close() {
        open = false;
    }
}
