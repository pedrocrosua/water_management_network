package es.ua.sd.wm.common.model;

/** Resultado de dar de baja una estación (WM_Registry y WM_Central lo comparten). */
public enum UnregistrationResult {
    /** Baja hecha. */
    UNREGISTERED,
    /** La estación no estaba registrada. */
    NOT_REGISTERED,
    /** La authKey no es la de la estación: solo ella puede darse de baja. */
    WRONG_KEY
}
