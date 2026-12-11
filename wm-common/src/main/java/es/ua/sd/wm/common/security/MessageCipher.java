package es.ua.sd.wm.common.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Cifrado simétrico de los mensajes: AES de 256 bits en modo GCM.
 *
 * <p>GCM cifra y además añade una etiqueta de 128 bits que comprueba que el mensaje no se ha
 * cambiado: si alguien modifica un solo byte por el camino, o se descifra con otra clave, falla.
 *
 * <p>Cada mensaje usa un IV (número aleatorio de un solo uso) de 12 bytes, que va delante del
 * texto cifrado. Todo junto se pasa a Base64 para enviarlo como texto por un socket o por Kafka.
 * Base64 nunca contiene '#', así que un mensaje cifrado no se confunde con uno en claro.
 */
public final class MessageCipher {

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int KEY_BITS = 256;
    private static final int KEY_BYTES = KEY_BITS / 8;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private MessageCipher() {
    }

    /** Crea una clave AES-256 aleatoria y la devuelve en Base64. */
    public static String newKey() {
        try {
            KeyGenerator generator = KeyGenerator.getInstance("AES");
            generator.init(KEY_BITS, RANDOM);
            return Base64.getEncoder().encodeToString(generator.generateKey().getEncoded());
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("AES is not available in this Java", impossible);
        }
    }

    /** Cifra un texto. El resultado es Base64(IV + texto cifrado + etiqueta). */
    public static String encrypt(String text, String key) {
        SecretKey secretKey = toSecretKey(key);
        byte[] iv = new byte[IV_BYTES];
        RANDOM.nextBytes(iv); // un IV nuevo en cada mensaje: nunca se repite con la misma clave
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(text.getBytes(StandardCharsets.UTF_8));

            byte[] message = new byte[IV_BYTES + encrypted.length];
            System.arraycopy(iv, 0, message, 0, IV_BYTES);
            System.arraycopy(encrypted, 0, message, IV_BYTES, encrypted.length);
            return Base64.getEncoder().encodeToString(message);
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("AES-GCM is not available in this Java", impossible);
        }
    }

    /**
     * Descifra lo que devolvió {@link #encrypt}.
     *
     * @throws DecryptionException si la clave no es la buena o el mensaje se ha modificado
     */
    public static String decrypt(String encryptedText, String key) {
        SecretKey secretKey = toSecretKey(key);
        byte[] message;
        try {
            message = Base64.getDecoder().decode(encryptedText);
        } catch (IllegalArgumentException notBase64) {
            throw new DecryptionException("The message is not valid Base64");
        }
        if (message.length <= IV_BYTES) {
            throw new DecryptionException("The message is too short");
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, secretKey, new GCMParameterSpec(TAG_BITS, message, 0, IV_BYTES));
            byte[] text = cipher.doFinal(message, IV_BYTES, message.length - IV_BYTES);
            return new String(text, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException wrongKeyOrModified) {
            // La etiqueta no coincide: otra clave, o alguien ha cambiado el mensaje.
            throw new DecryptionException("Wrong key or modified message");
        }
    }

    /**
     * Huella corta de una clave (8 caracteres hexadecimales de su SHA-256). Sirve para mostrar
     * qué clave tiene una estación sin enseñar la clave.
     */
    public static String fingerprint(String key) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 4);
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("SHA-256 is not available in this Java", impossible);
        }
    }

    /** Comprueba que una clave es AES-256 en Base64; si no, lanza IllegalArgumentException. */
    public static void requireValidKey(String key) {
        toSecretKey(key);
    }

    /** Convierte la clave en Base64 a la clave que usa Java. Solo admite claves de 256 bits. */
    private static SecretKey toSecretKey(String key) {
        if (key == null) {
            throw new IllegalArgumentException("Key must not be null");
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(key);
        } catch (IllegalArgumentException notBase64) {
            throw new IllegalArgumentException("Key must be Base64");
        }
        if (bytes.length != KEY_BYTES) {
            throw new IllegalArgumentException("Key must be " + KEY_BITS + " bits");
        }
        return new SecretKeySpec(bytes, "AES");
    }
}
