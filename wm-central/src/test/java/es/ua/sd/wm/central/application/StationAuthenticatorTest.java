package es.ua.sd.wm.central.application;

import es.ua.sd.wm.central.domain.AuditAction;
import es.ua.sd.wm.central.domain.AuditEvent;
import es.ua.sd.wm.central.domain.StationCredentials;
import es.ua.sd.wm.common.security.MessageCipher;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Test unitario: credenciales, claves y auditoría en memoria, y un reloj parado. */
class StationAuthenticatorTest {

    private static final Instant NOW = Instant.parse("2026-12-11T10:00:00Z");
    private static final Duration VALIDITY = Duration.ofDays(7);

    private final InMemoryCredentials credentials = new InMemoryCredentials();
    private final InMemoryStationKeys keys = new InMemoryStationKeys();
    private final RecordingConnections connections = new RecordingConnections();
    private final InMemoryAudit audit = new InMemoryAudit();
    private final StationAuthenticator authenticator = new StationAuthenticator(credentials, keys, connections,
            new AuditLog(audit), Clock.fixed(NOW, ZoneOffset.UTC), VALIDITY);
    private final String authKey = MessageCipher.newKey();

    @BeforeEach
    void registerTheStation() {
        credentials.save(new StationCredentials("WS-01", authKey, NOW.toString()));
    }

    @Test
    void credentialsAreValidUntilTheyExpire() {
        // Dada de alta hace 7 días menos un segundo: todavía valen.
        credentials.save(new StationCredentials("WS-01", authKey, NOW.minus(VALIDITY).plusSeconds(1).toString()));

        authenticate(NOW);

        assertThat(authenticator.credentialsExpireAt("WS-01")).contains(NOW.plusSeconds(1));
        assertThat(authenticator.credentialsExpireAt("WS-99")).isEmpty();
    }

    @Test
    void expiredCredentialsAreRejectedUntilTheStationSignsUpAgain() {
        credentials.save(new StationCredentials("WS-01", authKey, NOW.minus(VALIDITY).toString()));

        assertRejected(authenticator.authenticate("WS-01", proof(authKey, "WS-01", NOW, "88.1.2.3"), "10.0.0.7"),
                StationAuthenticator.EXPIRED_CREDENTIALS);
        assertThat(audit.events.getLast().detail()).contains("Credenciales caducadas");

        // Un alta nueva guarda otra fecha de alta, y las credenciales vuelven a valer.
        credentials.save(new StationCredentials("WS-01", authKey, NOW.toString()));
        authenticate(NOW.plusSeconds(1));
    }

    @Test
    void aValidProofGetsTheStationKeyEncryptedWithTheAuthKey() {
        AuthenticationResult result = authenticator.authenticate("WS-01",
                proof(authKey, "WS-01", NOW, "88.1.2.3"), "10.0.0.7");

        assertThat(result.accepted()).isTrue();
        assertThat(result.encryptedStationKey()).isNotEqualTo(result.stationKey());
        assertThat(MessageCipher.decrypt(result.encryptedStationKey(), authKey)).isEqualTo(result.stationKey());
        assertThat(keys.stored).containsEntry("WS-01", result.stationKey());
        AuditEvent event = audit.events.getLast();
        assertThat(event.action()).isEqualTo(AuditAction.AUTH_OK);
        assertThat(event.ip()).isEqualTo("88.1.2.3"); // la IP que declara la estación dentro de la prueba
    }

    @Test
    void theKeyIsReusedUntilItIsRevoked() {
        String first = authenticate(NOW).stationKey();
        assertThat(authenticate(NOW.plusSeconds(1)).stationKey()).isEqualTo(first);

        authenticator.revokeKey("WS-01");

        assertThat(keys.stored).doesNotContainKey("WS-01");
        assertThat(connections.revoked).containsExactly("WS-01");
        assertThat(authenticate(NOW.plusSeconds(2)).stationKey()).isNotEqualTo(first);
    }

    @Test
    void anUnregisteredStationIsRejected() {
        AuthenticationResult result = authenticator.authenticate("WS-02",
                proof(MessageCipher.newKey(), "WS-02", NOW, "88.1.2.3"), "10.0.0.7");

        assertRejected(result, StationAuthenticator.NOT_REGISTERED);
    }

    @Test
    void aProofEncryptedWithAnotherKeyIsRejected() {
        AuthenticationResult result = authenticator.authenticate("WS-01",
                proof(MessageCipher.newKey(), "WS-01", NOW, "88.1.2.3"), "10.0.0.7");

        assertRejected(result, StationAuthenticator.INVALID_CREDENTIALS);
    }

    @Test
    void aProofOfAnotherStationIsRejected() {
        AuthenticationResult result = authenticator.authenticate("WS-01",
                proof(authKey, "WS-09", NOW, "88.1.2.3"), "10.0.0.7");

        assertRejected(result, StationAuthenticator.INVALID_CREDENTIALS);
    }

    @Test
    void aProofOlderThanFiveMinutesIsRejected() {
        AuthenticationResult result = authenticator.authenticate("WS-01",
                proof(authKey, "WS-01", NOW.minusSeconds(6 * 60), "88.1.2.3"), "10.0.0.7");

        assertRejected(result, StationAuthenticator.EXPIRED_PROOF);
    }

    @Test
    void aRepeatedProofIsRejected() {
        String captured = proof(authKey, "WS-01", NOW, "88.1.2.3");
        assertThat(authenticator.authenticate("WS-01", captured, "10.0.0.7").accepted()).isTrue();

        AuthenticationResult replayed = authenticator.authenticate("WS-01", captured, "6.6.6.6");

        assertRejected(replayed, StationAuthenticator.REPEATED_PROOF);
    }

    private AuthenticationResult authenticate(Instant time) {
        AuthenticationResult result = authenticator.authenticate("WS-01", proof(authKey, "WS-01", time, "88.1.2.3"),
                "10.0.0.7");
        assertThat(result.accepted()).isTrue();
        return result;
    }

    private void assertRejected(AuthenticationResult result, String reason) {
        assertThat(result.accepted()).isFalse();
        assertThat(result.reason()).isEqualTo(reason);
        assertThat(result.stationKey()).isNull();
        assertThat(audit.events.getLast().action()).isEqualTo(AuditAction.AUTH_FAILED);
    }

    /** Lo que envía el Monitor: "stationId#hora#IP" cifrado con su authKey. */
    private static String proof(String key, String stationId, Instant time, String ip) {
        return MessageCipher.encrypt(stationId + "#" + time.toEpochMilli() + "#" + ip, key);
    }
}
