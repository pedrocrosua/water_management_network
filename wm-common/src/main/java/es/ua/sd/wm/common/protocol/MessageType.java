package es.ua.sd.wm.common.protocol;

/**
 * Primera palabra de cada mensaje de socket: indica qué significa.
 *
 * <p>Entre WM_Central y WM_WS_M solo van en claro AUTH, AUTH_OK y AUTH_KO. El resto va cifrado
 * con la clave de la estación (AES-256-GCM, en Base64), que WM_Central entrega en AUTH_OK.
 */
public enum MessageType {

    // WM_WS_M -> WM_Central
    /**
     * AUTH#stationId#prueba: la prueba es "stationId#hora#IP" cifrado con la authKey que dio
     * WM_Registry. Así la estación demuestra que tiene su authKey sin enviarla.
     */
    AUTH,
    /** HEALTH#stationId#OK: la estación sigue viva; cada segundo. */
    HEALTH,
    /** LEAK#stationId: se ha detectado una fuga. */
    LEAK,
    /** LEAK_CLEARED#stationId: la fuga está reparada. */
    LEAK_CLEARED,

    // WM_Central -> WM_WS_M
    /**
     * AUTH_OK#stationId#state#clave[#motivo]: aceptada; la clave de la estación va cifrada con su
     * authKey. Si está fuera de servicio, el motivo: BLOCKED, KEY_REVOKED o WEATHER.
     */
    AUTH_OK,
    /** AUTH_KO#reason: autenticación rechazada. */
    AUTH_KO,
    /** STATE#stationId#state[#motivo]: la estación ha cambiado de estado (motivo como en AUTH_OK). */
    STATE,
    /**
     * KEY_REVOKED: WM_Central ha revocado la clave de la estación, que tiene que volver a
     * autenticarse. El Monitor se lo reenvía a su Engine.
     */
    KEY_REVOKED,

    // WM_WS_E <-> WM_WS_M
    /** HELLO: el Engine acaba de conectarse a su Monitor. */
    HELLO,
    /** ID#stationId#location: el Monitor le dice al Engine qué estación es. */
    ID,
    /** KEY#clave: el Monitor le pasa al Engine la clave de cifrado de la estación. */
    KEY,
    /** PING#sequence: el Monitor comprueba el Engine; cada segundo. */
    PING,
    /** PONG#sequence#OK o PONG#sequence#KO: la respuesta del Engine. */
    PONG
}
