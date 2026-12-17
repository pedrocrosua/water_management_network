package es.ua.sd.wm.engine.application;

import es.ua.sd.wm.common.security.MessageCipher;

/**
 * La clave de cifrado de la estación. El Monitor se la pasa al Engine después de autenticarse en
 * WM_Central; sin ella, el Engine no puede hablar con WM_Central por Kafka.
 *
 * <p>Para probar la seguridad, el menú del Engine puede cambiarla por una inventada solo en este
 * extremo (simulateWrongKey) y volver después a la buena (restoreRightKey).
 */
public class EncryptionKey {

    // La escriben el hilo del Monitor y el del menú, y la leen los de Kafka.
    private volatile String key;
    // La clave buena mientras se simula una errónea; null si no se está simulando.
    private String rightKey;

    /** Clave nueva del Monitor (la estación se ha autenticado): si se simulaba una errónea, se acaba. */
    public synchronized void set(String newKey) {
        key = newKey;
        rightKey = null;
    }

    /** WM_Central ha revocado la clave: el Engine se queda sin ninguna. */
    public synchronized void forget() {
        key = null;
        rightKey = null;
    }

    /** La clave en Base64, o null si la estación aún no se ha autenticado o se la han revocado. */
    public String current() {
        return key;
    }

    /**
     * Opción del menú: el Engine pasa a usar una clave inventada, solo en este extremo. WM_Central no
     * entiende sus mensajes y el Engine no entiende las órdenes de WM_Central. False si aún no tiene clave.
     */
    public synchronized boolean simulateWrongKey() {
        if (key == null) {
            return false;
        }
        if (rightKey == null) {
            rightKey = key; // si ya se estaba simulando, se conserva la buena
        }
        key = MessageCipher.newKey();
        return true;
    }

    /** Opción del menú: vuelve a la clave buena. False si no se estaba simulando una errónea. */
    public synchronized boolean restoreRightKey() {
        if (rightKey == null) {
            return false;
        }
        key = rightKey;
        rightKey = null;
        return true;
    }
}
