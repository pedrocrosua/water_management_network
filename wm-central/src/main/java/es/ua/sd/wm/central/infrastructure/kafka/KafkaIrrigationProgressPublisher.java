package es.ua.sd.wm.central.infrastructure.kafka;

import es.ua.sd.wm.central.application.port.out.IrrigationProgressPublisher;
import es.ua.sd.wm.common.event.StationEvent;
import es.ua.sd.wm.common.event.Telemetry;
import es.ua.sd.wm.common.event.Topics;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reenvía a WM_FO el progreso de cada riego. El Engine lo envía cifrado y WM_FO no tiene la clave,
 * así que WM_Central lo publica en claro en su propio topic, como el resto de mensajes de WM_FO.
 */
@Component
class KafkaIrrigationProgressPublisher implements IrrigationProgressPublisher {

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;

    KafkaIrrigationProgressPublisher(KafkaTemplate<String, String> kafka, JsonMapper json) {
        this.kafka = kafka;
        this.json = json;
    }

    @Override
    public void publish(Telemetry telemetry) {
        // writerFor conserva el campo "type", como en el Engine: WM_FO lo lee como un StationEvent.
        String message = json.writerFor(StationEvent.class).writeValueAsString(telemetry);
        kafka.send(Topics.IRRIGATION_PROGRESS, telemetry.stationId(), message);
    }
}
