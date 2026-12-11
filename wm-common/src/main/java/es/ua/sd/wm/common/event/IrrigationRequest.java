package es.ua.sd.wm.common.event;

import es.ua.sd.wm.common.model.IrrigationSource;
import es.ua.sd.wm.common.validation.Validator;

/**
 * Pide a WM_Central que empiece un riego.
 *
 * @param requestId    id único; lo llevan todos los mensajes posteriores de esta petición
 * @param source       quién lo pide
 * @param operatorId   id del operario; null si no lo pide un operario
 * @param stationId    estación que debe regar
 * @param limitSeconds tiempo máximo de riego
 * @param sourceIp     IP del PC desde el que se pide, para la auditoría; puede ser null
 */
public record IrrigationRequest(
        String requestId,
        IrrigationSource source,
        String operatorId,
        String stationId,
        int limitSeconds,
        String sourceIp) {

    public IrrigationRequest {
        Validator.requireNonEmpty(requestId, "Request id");
        Validator.requireNonNull(source, "Source");
        Validator.requireNonEmpty(stationId, "Station id");
        Validator.requirePositive(limitSeconds, "Limit seconds");
        if (source == IrrigationSource.OPERATOR) {
            Validator.requireNonEmpty(operatorId, "Operator id");
        }
    }

    /** Petición sin IP (por ejemplo, el riego manual de una estación). */
    public IrrigationRequest(String requestId, IrrigationSource source, String operatorId, String stationId,
                             int limitSeconds) {
        this(requestId, source, operatorId, stationId, limitSeconds, null);
    }

    /** La misma petición con la IP desde la que se envía. */
    public IrrigationRequest withSourceIp(String ip) {
        return new IrrigationRequest(requestId, source, operatorId, stationId, limitSeconds, ip);
    }
}
