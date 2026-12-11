package es.ua.sd.wm.central.application;

import es.ua.sd.wm.central.application.port.out.CredentialRepository;
import es.ua.sd.wm.central.application.port.out.StationConnections;
import es.ua.sd.wm.central.application.port.out.StationKeyRepository;
import es.ua.sd.wm.central.domain.AuditAction;
import es.ua.sd.wm.central.domain.StationCredentials;
import es.ua.sd.wm.common.model.RegistrationResult;
import es.ua.sd.wm.common.model.UnregistrationResult;
import es.ua.sd.wm.common.security.MessageCipher;
import es.ua.sd.wm.common.validation.Validator;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Optional;

/**
 * Alta y baja de estaciones. Las pide WM_Registry por la API interna de WM_Central.
 *
 * <p>WM_Registry solo genera la authKey y se la entrega a la estación por HTTPS. Quien guarda las
 * credenciales y autentica a las estaciones es WM_Central (la errata del enunciado).
 */
public class StationRegistrations {

    private final CredentialRepository credentials;
    private final StationKeyRepository keys;
    private final StationConnections connections;
    private final StationRegistry stations;
    private final AuditLog audit;

    public StationRegistrations(CredentialRepository credentials, StationKeyRepository keys,
                                StationConnections connections, StationRegistry stations, AuditLog audit) {
        this.credentials = credentials;
        this.keys = keys;
        this.connections = connections;
        this.stations = stations;
        this.audit = audit;
    }

    /**
     * Da de alta una estación con la authKey que ha generado WM_Registry.
     *
     * @param ip IP de la estación que pidió el alta, para la auditoría
     */
    public synchronized RegistrationResult register(String stationId, String location, String authKey, String ip) {
        Validator.requireNonEmpty(stationId, "Station id");
        Validator.requireNonEmpty(location, "Location");
        MessageCipher.requireValidKey(authKey);
        if (credentials.find(stationId).isPresent()) {
            // No se sobrescribe: si no, cualquiera podría quitarle la identidad a una estación.
            audit.record(stationId, ip, AuditAction.ACCESS_DENIED, "Alta rechazada: la estación ya estaba registrada");
            return RegistrationResult.ALREADY_REGISTERED;
        }
        stations.register(stationId, location);
        credentials.save(new StationCredentials(stationId, authKey, Instant.now().toString()));
        audit.record(stationId, ip, AuditAction.REGISTERED, "Ubicación: " + location);
        return RegistrationResult.REGISTERED;
    }

    /**
     * Da de baja una estación. Solo la propia estación puede hacerlo: tiene que enviar su authKey.
     *
     * @param ip IP de quien pidió la baja, para la auditoría
     */
    public synchronized UnregistrationResult unregister(String stationId, String authKey, String ip) {
        Optional<StationCredentials> stored = credentials.find(stationId);
        if (stored.isEmpty()) {
            return UnregistrationResult.NOT_REGISTERED;
        }
        if (!sameKey(stored.get().authKey(), authKey)) {
            audit.record(stationId, ip, AuditAction.ACCESS_DENIED, "Baja rechazada: la authKey no es la de la estación");
            return UnregistrationResult.WRONG_KEY;
        }
        credentials.delete(stationId);
        keys.delete(stationId); // su clave de cifrado deja de valer
        connections.unregistered(stationId); // si su Monitor estaba conectado, se le echa
        audit.record(stationId, ip, AuditAction.UNREGISTERED, null);
        return UnregistrationResult.UNREGISTERED;
    }

    /** Las credenciales de una estación, si está registrada. */
    public Optional<StationCredentials> find(String stationId) {
        return credentials.find(stationId);
    }

    /**
     * Compara dos claves en tiempo constante: tarda lo mismo acierte o no, así que no se puede
     * adivinar la clave midiendo cuánto tarda la respuesta.
     */
    static boolean sameKey(String expected, String given) {
        if (given == null) {
            return false;
        }
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), given.getBytes(StandardCharsets.UTF_8));
    }
}
