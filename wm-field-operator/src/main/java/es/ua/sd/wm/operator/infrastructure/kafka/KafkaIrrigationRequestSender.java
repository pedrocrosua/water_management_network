package es.ua.sd.wm.operator.infrastructure.kafka;

import es.ua.sd.wm.common.event.IrrigationRequest;
import es.ua.sd.wm.common.event.Topics;
import es.ua.sd.wm.operator.application.port.out.IrrigationRequestSender;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publica la petición en JSON, con el id de la estación como clave. Va en claro: el enunciado no
 * pide cifrar los mensajes de WM_FO. Lleva la IP del PC del operario para la auditoría de WM_Central.
 */
public class KafkaIrrigationRequestSender implements IrrigationRequestSender {

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;
    private final String operatorIp;

    public KafkaIrrigationRequestSender(KafkaTemplate<String, String> kafka, JsonMapper json, String operatorIp) {
        this.kafka = kafka;
        this.json = json;
        this.operatorIp = operatorIp;
    }

    @Override
    public void send(IrrigationRequest request) {
        String message = json.writeValueAsString(request.withSourceIp(operatorIp));
        kafka.send(Topics.IRRIGATION_REQUESTS, request.stationId(), message);
    }
}
