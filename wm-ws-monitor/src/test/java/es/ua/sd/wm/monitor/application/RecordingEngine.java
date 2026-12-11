package es.ua.sd.wm.monitor.application;

import es.ua.sd.wm.monitor.application.port.out.EngineLink;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/** En lugar del Engine: apunta las claves que recibe y cuántas veces se le revocan. */
class RecordingEngine implements EngineLink {

    final List<String> keys = new CopyOnWriteArrayList<>();
    final AtomicInteger revocations = new AtomicInteger();

    @Override
    public void sendKey(String key) {
        keys.add(key);
    }

    @Override
    public void revokeKey() {
        revocations.incrementAndGet();
    }
}
