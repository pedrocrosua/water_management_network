package es.ua.sd.wm.central.infrastructure.kafka;

import es.ua.sd.wm.central.application.AuditLog;
import es.ua.sd.wm.central.application.IrrigationService;
import es.ua.sd.wm.central.domain.AuditAction;
import es.ua.sd.wm.common.event.CommandAck;
import es.ua.sd.wm.common.event.IrrigationEnded;
import es.ua.sd.wm.common.event.StationEvent;
import es.ua.sd.wm.common.event.Telemetry;
import es.ua.sd.wm.common.event.Topics;
import java.util.Optional;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lee lo que informan los Engines. Llega cifrado con la clave de cada estación, y la clave de
 * Kafka dice de qué estación es. El campo "type" del JSON indica el tipo de evento.
 */
@Component
class StationEventListener {

    private static final Logger log = LoggerFactory.getLogger(StationEventListener.class);

    private final IrrigationService irrigations;
    private final StationMessageCipher cipher;
    private final AuditLog audit;
    private final JsonMapper json;

    StationEventListener(IrrigationService irrigations, StationMessageCipher cipher, AuditLog audit, JsonMapper json) {
        this.irrigations = irrigations;
        this.cipher = cipher;
        this.audit = audit;
        this.json = json;
    }

    @KafkaListener(topics = Topics.STATION_TELEMETRY, groupId = KafkaTopics.CENTRAL_GROUP)
    void receive(ConsumerRecord<String, String> record) {
        String stationId = record.key();
        Optional<String> text = cipher.decrypt(stationId, record.value(), Topics.STATION_TELEMETRY);
        if (text.isEmpty()) {
            return; // ya queda en la auditoría
        }
        StationEvent event;
        try {
            event = json.readValue(text.get(), StationEvent.class);
        } catch (JacksonException | IllegalArgumentException invalid) {
            log.warn("Ignored an invalid station event: {}", text.get());
            return;
        }
        if (!event.stationId().equals(stationId)) {
            // Cifrado con la clave de una estación, pero en nombre de otra: no se acepta.
            audit.record(stationId, null, AuditAction.ACCESS_DENIED,
                    "Evento de Kafka en nombre de otra estación (" + event.stationId() + ")");
            return;
        }
        switch (event) {
            case CommandAck answer -> irrigations.commandAnswered(answer);
            case Telemetry telemetry -> irrigations.telemetryReceived(telemetry);
            case IrrigationEnded ended -> irrigations.irrigationEnded(ended);
        }
    }
}
