package es.ua.sd.wm.common.model;

/** Resultado de dar de alta una estación (WM_Registry y WM_Central lo comparten). */
public enum RegistrationResult {
    /** Alta hecha: la estación ya puede autenticarse en WM_Central. */
    REGISTERED,
    /** Ya estaba registrada: no se sobrescribe, así nadie puede quitarle la identidad a otra WS. */
    ALREADY_REGISTERED
}
