package es.ua.sd.wm.central.application;

/**
 * Lo que decide WM_Central ante un AUTH.
 *
 * @param accepted            true si la estación ha demostrado quién es
 * @param reason              por qué se rechaza (va en AUTH_KO); null si se acepta
 * @param stationKey          la clave de cifrado de la estación, para cifrar su conexión
 * @param encryptedStationKey esa misma clave cifrada con la authKey: es lo que viaja en AUTH_OK
 */
public record AuthenticationResult(boolean accepted, String reason, String stationKey, String encryptedStationKey) {

    public static AuthenticationResult ok(String stationKey, String encryptedStationKey) {
        return new AuthenticationResult(true, null, stationKey, encryptedStationKey);
    }

    public static AuthenticationResult rejected(String reason) {
        return new AuthenticationResult(false, reason, null, null);
    }
}
