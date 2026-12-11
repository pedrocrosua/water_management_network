package es.ua.sd.wm.common.security;

/** Un mensaje no se ha podido descifrar: la clave no es la buena o alguien lo ha modificado. */
public class DecryptionException extends RuntimeException {

    public DecryptionException(String message) {
        super(message);
    }
}
