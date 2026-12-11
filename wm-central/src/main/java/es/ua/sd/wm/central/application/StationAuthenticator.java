package es.ua.sd.wm.central.application;

import es.ua.sd.wm.central.application.port.out.CredentialRepository;
import es.ua.sd.wm.central.application.port.out.StationConnections;
import es.ua.sd.wm.central.application.port.out.StationKeyRepository;
import es.ua.sd.wm.central.domain.AuditAction;
import es.ua.sd.wm.central.domain.StationCredentials;
import es.ua.sd.wm.common.security.DecryptionException;
import es.ua.sd.wm.common.security.MessageCipher;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Autentica a las estaciones y gestiona su clave de cifrado (lo hace WM_Central, no WM_Registry).
 *
 * <p>La estación envía una prueba: "stationId#hora#IP" cifrado con su authKey. Si WM_Central la
 * descifra con la authKey que tiene guardada, la estación es quien dice ser, y la authKey nunca
 * ha viajado. Entonces recibe su clave de cifrado, cifrada a su vez con la authKey.
 */
public class StationAuthenticator {

    /** Una prueba caduca a los 5 minutos: un AUTH capturado no sirve más tarde. */
    static final Duration PROOF_VALIDITY = Duration.ofMinutes(5);

    // Razones de AUTH_KO: viajan en el mensaje, así que solo ASCII y sin '#'.
    static final String NOT_REGISTERED = "Station not registered";
    static final String INVALID_CREDENTIALS = "Invalid credentials";
    static final String EXPIRED_PROOF = "Expired proof";
    static final String REPEATED_PROOF = "Repeated proof";

    private final CredentialRepository credentials;
    private final StationKeyRepository keys;
    private final StationConnections connections;
    private final AuditLog audit;
    private final Clock clock;
    // Hora de la última prueba aceptada de cada estación: una prueba repetida se rechaza.
    private final Map<String, Long> lastProofTimes = new HashMap<>();

    public StationAuthenticator(CredentialRepository credentials, StationKeyRepository keys,
                                StationConnections connections, AuditLog audit, Clock clock) {
        this.credentials = credentials;
        this.keys = keys;
        this.connections = connections;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * Comprueba la prueba de un AUTH.
     *
     * @param connectionIp la IP de la conexión, por si la estación no declara una válida
     */
    public synchronized AuthenticationResult authenticate(String stationId, String proof, String connectionIp) {
        Optional<StationCredentials> stored = credentials.find(stationId);
        if (stored.isEmpty()) {
            return reject(stationId, connectionIp, NOT_REGISTERED, "La estación no está registrada");
        }
        String authKey = stored.get().authKey();

        String[] parts;
        try {
            parts = MessageCipher.decrypt(proof, authKey).split("#");
        } catch (DecryptionException wrongKey) {
            return reject(stationId, connectionIp, INVALID_CREDENTIALS, "La prueba no está cifrada con su authKey");
        }
        if (parts.length != 3 || !parts[0].equals(stationId)) {
            return reject(stationId, connectionIp, INVALID_CREDENTIALS, "La prueba no es de esta estación");
        }
        long proofTime;
        try {
            proofTime = Long.parseLong(parts[1]);
        } catch (NumberFormatException notANumber) {
            return reject(stationId, connectionIp, INVALID_CREDENTIALS, "La prueba no lleva una hora válida");
        }
        if (Math.abs(clock.millis() - proofTime) > PROOF_VALIDITY.toMillis()) {
            return reject(stationId, connectionIp, EXPIRED_PROOF, "La prueba tiene más de 5 minutos");
        }
        Long lastTime = lastProofTimes.get(stationId);
        if (lastTime != null && proofTime <= lastTime) {
            return reject(stationId, connectionIp, REPEATED_PROOF, "Prueba repetida: posible ataque de repetición");
        }
        lastProofTimes.put(stationId, proofTime);

        String ip = isIpAddress(parts[2]) ? parts[2] : connectionIp;
        String stationKey = keyFor(stationId);
        audit.record(stationId, ip, AuditAction.AUTH_OK,
                "Clave " + MessageCipher.fingerprint(stationKey) + "; conexión desde " + connectionIp);
        return AuthenticationResult.ok(stationKey, MessageCipher.encrypt(stationKey, authKey));
    }

    /**
     * «Restaurar clave»: borra la clave de la estación y echa a su Monitor, que tendrá que
     * autenticarse otra vez para recibir una nueva.
     */
    public synchronized void revokeKey(String stationId) {
        keys.delete(stationId);
        connections.keyRevoked(stationId);
    }

    /** La huella de la clave en vigor (nunca la clave), para mostrarla. */
    public Optional<String> keyFingerprint(String stationId) {
        return keys.find(stationId).map(MessageCipher::fingerprint);
    }

    /** La clave de la estación: se reutiliza la que tenga y, si no tiene, se crea una nueva. */
    private String keyFor(String stationId) {
        Optional<String> stored = keys.find(stationId);
        if (stored.isPresent()) {
            return stored.get();
        }
        String newKey = MessageCipher.newKey();
        keys.save(stationId, newKey);
        return newKey;
    }

    private AuthenticationResult reject(String stationId, String ip, String reason, String detail) {
        audit.record(stationId, ip, AuditAction.AUTH_FAILED, detail);
        return AuthenticationResult.rejected(reason);
    }

    /** La IP que declara la estación solo se usa si lo parece: así no se cuela otro texto en la auditoría. */
    private static boolean isIpAddress(String text) {
        return text.matches("[0-9A-Fa-f.:]{2,45}");
    }
}
