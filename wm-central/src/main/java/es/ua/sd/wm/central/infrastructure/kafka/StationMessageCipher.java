package es.ua.sd.wm.central.infrastructure.kafka;

import es.ua.sd.wm.central.application.AuditLog;
import es.ua.sd.wm.central.application.StationRegistry;
import es.ua.sd.wm.central.application.port.out.StationKeyRepository;
import es.ua.sd.wm.central.domain.AuditAction;
import es.ua.sd.wm.common.security.DecryptionException;
import es.ua.sd.wm.common.security.MessageCipher;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * Cifra y descifra los mensajes de Kafka entre WM_Central y los Engines con la clave de cada
 * estación, la misma que usa su Monitor en el socket. La clave del mensaje de Kafka es el id de la
 * estación y va en claro: dice con qué clave descifrar, y no es un secreto.
 */
@Component
class StationMessageCipher {

    private static final Logger log = LoggerFactory.getLogger(StationMessageCipher.class);

    private final StationKeyRepository keys;
    private final AuditLog audit;
    private final StationRegistry registry;

    /**
     * El registro llega con @Lazy porque hay un ciclo: StationRegistry avisa de cada cambio a Kafka
     * (KafkaStationStatusPublisher usa KafkaPublisher, que usa esta clase) y esta clase avisa a
     * StationRegistry. Con @Lazy, Spring pasa aquí un intermediario y crea el registro de verdad la
     * primera vez que se usa.
     */
    StationMessageCipher(StationKeyRepository keys, AuditLog audit, @Lazy StationRegistry registry) {
        this.keys = keys;
        this.audit = audit;
        this.registry = registry;
    }

    /** El texto cifrado con la clave de la estación; vacío si no tiene (no se ha autenticado o se le revocó). */
    Optional<String> encrypt(String stationId, String text) {
        Optional<String> key = keys.find(stationId);
        if (key.isEmpty()) {
            log.warn("{} has no encryption key: message not sent", stationId);
            return Optional.empty();
        }
        return Optional.of(MessageCipher.encrypt(text, key.get()));
    }

    /**
     * El texto descifrado. Vacío, y queda en la auditoría, si la estación no tiene clave o si el
     * mensaje no se cifró con ella (otra clave o un mensaje modificado por el camino). En ese último
     * caso la tarjeta del panel muestra el aviso hasta que llegue un mensaje que se descifre bien.
     */
    Optional<String> decrypt(String stationId, String message, String topic) {
        if (stationId == null) {
            audit.record("unknown", null, AuditAction.DECRYPT_FAILED, "Mensaje de " + topic + " sin id de estación");
            return Optional.empty();
        }
        Optional<String> key = keys.find(stationId);
        if (key.isEmpty()) {
            audit.record(stationId, null, AuditAction.DECRYPT_FAILED,
                    "Mensaje de " + topic + " de una estación sin clave");
            return Optional.empty();
        }
        String text;
        try {
            text = MessageCipher.decrypt(message, key.get());
        } catch (DecryptionException wrongKeyOrModified) {
            registry.messagesNotUnderstood(stationId);
            audit.record(stationId, null, AuditAction.DECRYPT_FAILED,
                    "Mensaje de " + topic + " que no se descifra con la clave de la estación");
            return Optional.empty();
        }
        registry.messagesUnderstood(stationId); // si había aviso, las claves vuelven a coincidir
        return Optional.of(text);
    }
}
