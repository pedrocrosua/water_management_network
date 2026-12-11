package es.ua.sd.wm.engine.infrastructure.kafka;

import es.ua.sd.wm.common.event.IrrigationRequest;
import es.ua.sd.wm.common.event.Topics;
import es.ua.sd.wm.common.security.MessageCipher;
import es.ua.sd.wm.engine.application.EncryptionKey;
import es.ua.sd.wm.engine.application.port.out.IrrigationRequestSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publica el riego manual en el mismo topic que usan los operarios, pero cifrado con la clave de la
 * estación: WM_Central solo acepta en claro las peticiones de los operarios.
 */
public class KafkaIrrigationRequestSender implements IrrigationRequestSender {

    private static final Logger log = LoggerFactory.getLogger(KafkaIrrigationRequestSender.class);

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;
    private final EncryptionKey key;

    public KafkaIrrigationRequestSender(KafkaTemplate<String, String> kafka, JsonMapper json, EncryptionKey key) {
        this.kafka = kafka;
        this.json = json;
        this.key = key;
    }

    @Override
    public void send(IrrigationRequest request) {
        String stationKey = key.current();
        if (stationKey == null) {
            log.warn("No encryption key (the station is not authenticated): request {} not sent", request.requestId());
            return;
        }
        String message = MessageCipher.encrypt(json.writeValueAsString(request), stationKey);
        kafka.send(Topics.IRRIGATION_REQUESTS, request.stationId(), message);
    }
}
