package es.ua.sd.wm.central.domain;

import es.ua.sd.wm.common.validation.Validator;

/**
 * Un evento de la auditoría.
 *
 * @param timestamp cuándo: fecha y hora ISO-8601 en UTC
 * @param actor     quién: el id de una WS o de un operario, o un módulo como WM_W
 * @param ip        desde dónde; null si no se conoce
 * @param action    qué ha pasado
 * @param detail    parámetros o descripción; puede ser null
 */
public record AuditEvent(String timestamp, String actor, String ip, AuditAction action, String detail) {

    public AuditEvent {
        Validator.requireNonEmpty(timestamp, "Timestamp");
        Validator.requireNonEmpty(actor, "Actor");
        Validator.requireNonNull(action, "Action");
    }
}
