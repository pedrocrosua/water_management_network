package es.ua.sd.wm.registry.web;

import es.ua.sd.wm.common.model.RegistrationResult;
import es.ua.sd.wm.common.security.MessageCipher;
import es.ua.sd.wm.common.web.ClientAddress;
import es.ua.sd.wm.registry.central.CentralRegistrations;
import es.ua.sd.wm.registry.central.CentralUnavailableException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API REST de WM_Registry (en Railway, siempre por HTTPS):
 * <ul>
 *   <li>PUT /api/stations/{id}: alta. Genera la authKey de la estación y se la devuelve.</li>
 *   <li>DELETE /api/stations/{id}: baja. La estación demuestra quién es con X-Auth-Key.</li>
 *   <li>GET /api/stations/{id}: consulta si está registrada.</li>
 * </ul>
 * Los mensajes de error los ve el usuario en el Monitor, por eso van en castellano.
 */
@RestController
@RequestMapping("/api/stations")
class StationController {

    private static final Logger log = LoggerFactory.getLogger(StationController.class);

    /** Cuerpo del alta. */
    record SignUpRequest(String location) {
    }

    /** Respuesta del alta: la authKey solo se envía esta vez, y por HTTPS. */
    record SignUpResponse(String stationId, String location, String authKey) {
    }

    /** Respuesta de error. */
    record ErrorResponse(String error) {
    }

    private final CentralRegistrations central;

    StationController(CentralRegistrations central) {
        this.central = central;
    }

    @PutMapping("/{stationId}")
    ResponseEntity<?> signUp(@PathVariable String stationId, @RequestBody(required = false) SignUpRequest body,
                             HttpServletRequest request) {
        if (!isValidStationId(stationId) || body == null || body.location() == null || body.location().isBlank()) {
            return error(HttpStatus.BAD_REQUEST,
                    "Hace falta un id de estación (letras, números y guiones) y una ubicación");
        }
        String location = body.location().trim();
        String clientIp = clientIp(request);
        String authKey = MessageCipher.newKey(); // AES-256 aleatoria: la credencial de la estación
        if (central.register(stationId, location, authKey, clientIp) == RegistrationResult.ALREADY_REGISTERED) {
            log.warn("Sign-up of {} from {} rejected: already registered", stationId, clientIp);
            return error(HttpStatus.CONFLICT, "La estación " + stationId + " ya está registrada");
        }
        log.info("{} registered from {}", stationId, clientIp);
        return ResponseEntity.status(HttpStatus.CREATED).body(new SignUpResponse(stationId, location, authKey));
    }

    @DeleteMapping("/{stationId}")
    ResponseEntity<?> signOff(@PathVariable String stationId,
                              @RequestHeader(name = "X-Auth-Key", required = false) String authKey,
                              HttpServletRequest request) {
        String clientIp = clientIp(request);
        return switch (central.unregister(stationId, authKey, clientIp)) {
            case UNREGISTERED -> {
                log.info("{} unregistered from {}", stationId, clientIp);
                yield ResponseEntity.noContent().build();
            }
            case NOT_REGISTERED -> error(HttpStatus.NOT_FOUND, "La estación " + stationId + " no está registrada");
            case WRONG_KEY -> {
                log.warn("Sign-off of {} from {} rejected: wrong auth key", stationId, clientIp);
                yield error(HttpStatus.FORBIDDEN, "Solo la propia estación, con su clave, puede darse de baja");
            }
        };
    }

    @GetMapping("/{stationId}")
    ResponseEntity<?> find(@PathVariable String stationId) {
        Optional<String> registration = central.find(stationId);
        if (registration.isEmpty()) {
            return error(HttpStatus.NOT_FOUND, "La estación " + stationId + " no está registrada");
        }
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(registration.get());
    }

    @ExceptionHandler(CentralUnavailableException.class)
    ResponseEntity<ErrorResponse> centralUnavailable(CentralUnavailableException problem) {
        log.error("WM_Central is not available: {}", problem.getMessage());
        return error(HttpStatus.SERVICE_UNAVAILABLE, "WM_Central no está disponible; inténtelo más tarde");
    }

    /** Los mismos ids que acepta el resto del sistema, por ejemplo WS-01. */
    private static boolean isValidStationId(String stationId) {
        return stationId != null && stationId.matches("[A-Za-z0-9-]{1,20}");
    }

    private static String clientIp(HttpServletRequest request) {
        return ClientAddress.of(request.getHeader("X-Real-IP"), request.getHeader("X-Forwarded-For"),
                request.getRemoteAddr());
    }

    private static ResponseEntity<ErrorResponse> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(new ErrorResponse(message));
    }
}
