package es.ua.sd.wm.central.domain;

/** Qué ha pasado. Cada evento de la auditoría lleva uno de estos tipos. */
public enum AuditAction {

    // Seguridad
    /** Una WS se ha dado de alta en WM_Registry. */
    REGISTERED,
    /** Una WS se ha dado de baja. */
    UNREGISTERED,
    /** Una WS se ha autenticado en WM_Central. */
    AUTH_OK,
    /** Autenticación rechazada: sin registro, credenciales incorrectas o petición caducada. */
    AUTH_FAILED,
    /** WM_Central ha borrado la clave de cifrado de una WS. */
    KEY_REVOKED,
    /** Ha llegado un mensaje que no se puede descifrar (otra clave o mensaje modificado). */
    DECRYPT_FAILED,
    /** Una llamada a la API interna sin el token correcto. */
    ACCESS_DENIED,

    // Operación
    /** Una WS ha cambiado de estado. */
    STATE_CHANGED,
    /** Fuga detectada en una WS. */
    LEAK,
    /** Fuga reparada. */
    LEAK_CLEARED,
    /** WM_Central ha bloqueado una WS (o todas). */
    BLOCKED,
    /** WM_Central ha vuelto a activar una WS (o todas). */
    ACTIVATED,
    /** Petición de riego recibida. */
    IRRIGATION_REQUESTED,
    /** Petición de riego denegada. */
    IRRIGATION_DENIED,
    /** La WS ha abierto la válvula. */
    IRRIGATION_STARTED,
    /** Fin de un riego, con su motivo y los litros. */
    IRRIGATION_ENDED,
    /** WM_W avisa de mal tiempo (helada o lluvia) en la ciudad de una WS. */
    WEATHER_ALERT,
    /** WM_W avisa de que el tiempo vuelve a ser bueno. */
    WEATHER_ALERT_CANCELLED,
    /** Cualquier otro error. */
    ERROR
}
