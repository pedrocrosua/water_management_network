package es.ua.sd.wm.central.infrastructure.kafka;

import es.ua.sd.wm.central.application.port.out.StationCommandSender;
import es.ua.sd.wm.common.event.StationCommand;
import es.ua.sd.wm.common.event.Topics;
import org.springframework.stereotype.Component;

/**
 * Las órdenes llegan a todos los Engines; cada uno se queda con las que llevan su id de estación
 * como clave. Van cifradas con la clave de la estación: solo su Engine puede leerlas.
 */
@Component
class KafkaStationCommandSender implements StationCommandSender {

    private final KafkaPublisher publisher;

    KafkaStationCommandSender(KafkaPublisher publisher) {
        this.publisher = publisher;
    }

    @Override
    public void send(StationCommand command) {
        publisher.publishEncrypted(Topics.STATION_COMMANDS, command.stationId(), command);
    }
}
