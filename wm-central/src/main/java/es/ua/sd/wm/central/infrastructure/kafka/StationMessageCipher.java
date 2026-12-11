package es.ua.sd.wm.central.infrastructure.kafka;

import es.ua.sd.wm.central.application.AuditLog;
import es.ua.sd.wm.central.application.port.out.StationKeyRepository;
import es.ua.sd.wm.central.domain.AuditAction;
import es.ua.sd.wm.common.security.DecryptionException;
import es.ua.sd.wm.common.security.MessageCipher;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    StationMessageCipher(StationKeyRepository keys, AuditLog audit) {
        this.keys = keys;
        this.audit = audit;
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
     * mensaje no se cifró con ella (otra clave o un mensaje modificado por el camino).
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
        try {
            return Optional.of(MessageCipher.decrypt(message, key.get()));
        } catch (DecryptionException wrongKeyOrModified) {
            audit.record(stationId, null, AuditAction.DECRYPT_FAILED,
                    "Mensaje de " + topic + " que no se descifra con la clave de la estación");
            return Optional.empty();
        }
    }
}
