package es.ua.sd.wm.central.infrastructure.kafka;

import java.util.Optional;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Envía mensajes a un topic de Kafka como texto JSON: en claro para WM_FO y cifrados para los Engines. */
@Component
class KafkaPublisher {

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;
    private final StationMessageCipher cipher;

    KafkaPublisher(KafkaTemplate<String, String> kafka, JsonMapper json, StationMessageCipher cipher) {
        this.kafka = kafka;
        this.json = json;
        this.cipher = cipher;
    }

    /** La clave decide la partición: los mensajes con la misma clave mantienen su orden. */
    void publish(String topic, String key, Object message) {
        kafka.send(topic, key, json.writeValueAsString(message));
    }

    /**
     * Para el Engine de una estación: el JSON va cifrado con la clave de esa estación y la clave
     * de Kafka es su id. Si la estación no tiene clave, el mensaje no se envía.
     */
    void publishEncrypted(String topic, String stationId, Object message) {
        Optional<String> encrypted = cipher.encrypt(stationId, json.writeValueAsString(message));
        if (encrypted.isPresent()) {
            kafka.send(topic, stationId, encrypted.get());
        }
    }
}
