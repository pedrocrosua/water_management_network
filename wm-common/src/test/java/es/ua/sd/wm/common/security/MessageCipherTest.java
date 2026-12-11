package es.ua.sd.wm.common.security;

import java.util.Base64;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageCipherTest {

    private static final String TEXT = "{\"stationId\":\"WS-01\",\"litres\":12.5} HEALTH#WS-01#OK ñ";

    @Test
    void decryptReturnsTheOriginalText() {
        String key = MessageCipher.newKey();

        String encrypted = MessageCipher.encrypt(TEXT, key);

        assertEquals(TEXT, MessageCipher.decrypt(encrypted, key));
    }

    @Test
    void theSameTextIsEncryptedDifferentlyEachTimeBecauseTheIvIsRandom() {
        String key = MessageCipher.newKey();

        assertNotEquals(MessageCipher.encrypt(TEXT, key), MessageCipher.encrypt(TEXT, key));
    }

    @Test
    void theEncryptedTextIsBase64AndHasNoHashSign() {
        String encrypted = MessageCipher.encrypt(TEXT, MessageCipher.newKey());

        assertFalse(encrypted.contains("#"));
        assertFalse(encrypted.contains("WS-01"));
        Base64.getDecoder().decode(encrypted); // no lanza: es Base64 válido
    }

    @Test
    void anotherKeyCannotDecryptTheMessage() {
        String encrypted = MessageCipher.encrypt(TEXT, MessageCipher.newKey());

        assertThrows(DecryptionException.class, () -> MessageCipher.decrypt(encrypted, MessageCipher.newKey()));
    }

    @Test
    void aModifiedMessageIsRejected() {
        String key = MessageCipher.newKey();
        byte[] message = Base64.getDecoder().decode(MessageCipher.encrypt(TEXT, key));
        message[message.length - 1] ^= 1; // un MITM cambia un solo bit
        String modified = Base64.getEncoder().encodeToString(message);

        assertThrows(DecryptionException.class, () -> MessageCipher.decrypt(modified, key));
    }

    @Test
    void textThatIsNotEncryptedIsRejected() {
        String key = MessageCipher.newKey();

        assertThrows(DecryptionException.class, () -> MessageCipher.decrypt("HEALTH#WS-01#OK", key));
        assertThrows(DecryptionException.class, () -> MessageCipher.decrypt("QUJD", key));
    }

    @Test
    void newKeysHave256BitsAndAreDifferent() {
        String key = MessageCipher.newKey();

        assertEquals(32, Base64.getDecoder().decode(key).length);
        assertNotEquals(key, MessageCipher.newKey());
    }

    @Test
    void keysThatAreNot256BitsAreRejected() {
        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);

        assertThrows(IllegalArgumentException.class, () -> MessageCipher.encrypt(TEXT, shortKey));
        assertThrows(IllegalArgumentException.class, () -> MessageCipher.encrypt(TEXT, "not base64!"));
        assertThrows(IllegalArgumentException.class, () -> MessageCipher.encrypt(TEXT, null));
    }

    @Test
    void theFingerprintIsShortStableAndDoesNotRevealTheKey() {
        String key = MessageCipher.newKey();

        String fingerprint = MessageCipher.fingerprint(key);

        assertEquals(8, fingerprint.length());
        assertTrue(fingerprint.matches("[0-9a-f]{8}"));
        assertEquals(fingerprint, MessageCipher.fingerprint(key));
        assertNotEquals(fingerprint, MessageCipher.fingerprint(MessageCipher.newKey()));
    }
}
