package es.ua.sd.wm.engine.application;

/**
 * La clave de cifrado de la estación. El Monitor se la pasa al Engine después de autenticarse en
 * WM_Central; sin ella, el Engine no puede hablar con WM_Central por Kafka.
 */
public class EncryptionKey {

    // La escribe el hilo del Monitor y la leen los de Kafka.
    private volatile String key;

    public void set(String newKey) {
        key = newKey;
    }

    public void forget() {
        key = null;
    }

    /** La clave en Base64, o null si la estación aún no se ha autenticado o se la han revocado. */
    public String current() {
        return key;
    }
}
