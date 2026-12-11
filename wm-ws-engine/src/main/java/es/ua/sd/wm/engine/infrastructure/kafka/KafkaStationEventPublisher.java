package es.ua.sd.wm.engine.infrastructure.kafka;

import es.ua.sd.wm.common.event.StationEvent;
import es.ua.sd.wm.common.event.Topics;
import es.ua.sd.wm.common.security.MessageCipher;
import es.ua.sd.wm.engine.application.EncryptionKey;
import es.ua.sd.wm.engine.application.port.out.StationEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publica los eventos de la estación en JSON cifrado con la clave de la estación (AES-256-GCM).
 * La clave de Kafka es el id de la estación, en claro: así WM_Central sabe con qué clave descifrar.
 */
public class KafkaStationEventPublisher implements StationEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(KafkaStationEventPublisher.class);

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;
    private final EncryptionKey key;

    public KafkaStationEventPublisher(KafkaTemplate<String, String> kafka, JsonMapper json, EncryptionKey key) {
        this.kafka = kafka;
        this.json = json;
        this.key = key;
    }

    @Override
    public void publish(StationEvent event) {
        String stationKey = key.current();
        if (stationKey == null) {
            log.warn("No encryption key (the station is not authenticated): {} not sent", event.getClass().getSimpleName());
            return;
        }
        // writerFor conserva el campo "type", que indica al lector qué tipo de evento es.
        String message = json.writerFor(StationEvent.class).writeValueAsString(event);
        kafka.send(Topics.STATION_TELEMETRY, event.stationId(), MessageCipher.encrypt(message, stationKey));
    }
}
