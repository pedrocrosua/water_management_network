package es.ua.sd.wm.apicentral.web;

import es.ua.sd.wm.apicentral.central.CentralUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Si WM_Central no contesta, cualquier petición recibe un 503 que el Front muestra tal cual. */
@RestControllerAdvice
class CentralUnavailableHandler {

    private static final Logger log = LoggerFactory.getLogger(CentralUnavailableHandler.class);

    @ExceptionHandler(CentralUnavailableException.class)
    ResponseEntity<ErrorResponse> centralUnavailable(CentralUnavailableException problem) {
        log.error("WM_Central is not available: {}", problem.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ErrorResponse("WM_Central no está disponible"));
    }
}
