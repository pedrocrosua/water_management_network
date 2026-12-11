package es.ua.sd.wm.central.infrastructure.kafka;

import es.ua.sd.wm.central.application.AuditLog;
import es.ua.sd.wm.central.application.IrrigationService;
import es.ua.sd.wm.central.domain.AuditAction;
import es.ua.sd.wm.common.event.IrrigationRequest;
import es.ua.sd.wm.common.event.Topics;
import es.ua.sd.wm.common.model.IrrigationSource;
import java.util.Map;
import java.util.Optional;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.ConsumerSeekAware;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lee las peticiones de riego. Todas las instancias de WM_Central usan el mismo grupo
 * ("central"): si hubiera varias, Kafka les repartiría las peticiones (consumidores que compiten).
 */
@Component
class IrrigationRequestListener implements ConsumerSeekAware {

    private static final Logger log = LoggerFactory.getLogger(IrrigationRequestListener.class);

    private final IrrigationService irrigations;
    private final StationMessageCipher cipher;
    private final AuditLog audit;
    private final JsonMapper json;

    IrrigationRequestListener(IrrigationService irrigations, StationMessageCipher cipher, AuditLog audit,
                              JsonMapper json) {
        this.irrigations = irrigations;
        this.cipher = cipher;
        this.audit = audit;
        this.json = json;
    }

    /**
     * Al arrancar se empieza por el final del topic: las peticiones enviadas mientras WM_Central
     * estaba caída no se atienden, porque el operario ya vio "Imposible conectar con WM_Central".
     */
    @Override
    public void onPartitionsAssigned(Map<TopicPartition, Long> assignments, ConsumerSeekCallback callback) {
        callback.seekToEnd(assignments.keySet());
    }

    /**
     * Las peticiones de WM_FO llegan en claro (el enunciado no pide cifrarlas) y las del menú de
     * una estación, cifradas con su clave. Cada tipo solo se acepta de quien puede enviarlo.
     */
    @KafkaListener(topics = Topics.IRRIGATION_REQUESTS, groupId = KafkaTopics.CENTRAL_GROUP)
    void receive(ConsumerRecord<String, String> record) {
        String message = record.value();
        if (message.trim().startsWith("{")) {
            receiveFromOperator(message);
        } else {
            receiveFromStation(record.key(), message); // el Base64 nunca empieza por '{'
        }
    }

    private void receiveFromOperator(String message) {
        IrrigationRequest request = parse(message);
        if (request == null) {
            return;
        }
        if (request.source() != IrrigationSource.OPERATOR) {
            // Una estación tiene que cifrar su petición: en claro, cualquiera podría hacerse pasar por ella.
            audit.record(request.stationId(), null, AuditAction.ACCESS_DENIED,
                    "Petición de riego de una estación sin cifrar (" + request.requestId() + ")");
            return;
        }
        irrigations.request(request);
    }

    private void receiveFromStation(String stationId, String message) {
        Optional<String> text = cipher.decrypt(stationId, message, Topics.IRRIGATION_REQUESTS);
        if (text.isEmpty()) {
            return; // ya queda en la auditoría
        }
        IrrigationRequest request = parse(text.get());
        if (request == null) {
            return;
        }
        if (request.source() != IrrigationSource.STATION || !request.stationId().equals(stationId)) {
            audit.record(stationId, null, AuditAction.ACCESS_DENIED,
                    "Petición cifrada que no es un riego manual de esta estación (" + request.requestId() + ")");
            return;
        }
        irrigations.request(request);
    }

    /** La petición, o null si el JSON no es válido. */
    private IrrigationRequest parse(String text) {
        try {
            return json.readValue(text, IrrigationRequest.class);
        } catch (JacksonException | IllegalArgumentException invalid) {
            log.warn("Ignored an invalid irrigation request: {}", text);
            return null;
        }
    }
}
