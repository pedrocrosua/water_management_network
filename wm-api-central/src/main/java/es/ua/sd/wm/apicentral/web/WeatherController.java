package es.ua.sd.wm.apicentral.web;

import es.ua.sd.wm.apicentral.central.CentralApi;
import es.ua.sd.wm.common.web.ClientAddress;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lo que envía WM_W cada 4 segundos:
 * <ul>
 *   <li>PUT /api/weather/{id}: la lectura del tiempo de la estación (para el Front).</li>
 *   <li>PUT /api/alerts/{id}: alerta de helada o lluvia; la estación deja de regar.</li>
 *   <li>DELETE /api/alerts/{id}: el tiempo vuelve a ser bueno.</li>
 * </ul>
 * Solo se aceptan con el token de WM_W en la cabecera X-Alerts-Token: si no, cualquiera podría
 * inventarse una alerta y parar todas las estaciones.
 */
@RestController
@RequestMapping("/api")
class WeatherController {

    private static final Logger log = LoggerFactory.getLogger(WeatherController.class);

    private final CentralApi central;
    private final String alertsToken;

    WeatherController(CentralApi central, @Value("${alerts.token}") String alertsToken) {
        this.central = central;
        this.alertsToken = alertsToken;
        if (alertsToken == null || alertsToken.isBlank()) {
            log.warn("ALERTS_TOKEN is not set: every reading and alert from WM_W will be rejected");
        }
    }

    @PutMapping("/weather/{stationId}")
    ResponseEntity<?> reading(@PathVariable String stationId, @RequestBody String reading,
                              @RequestHeader(name = "X-Alerts-Token", required = false) String token,
                              HttpServletRequest request) {
        ResponseEntity<ErrorResponse> rejected = check(stationId, token, request);
        if (rejected != null) {
            return rejected;
        }
        return central.put("/internal/weather/" + stationId, reading, clientIp(request));
    }

    @PutMapping("/alerts/{stationId}")
    ResponseEntity<?> alert(@PathVariable String stationId, @RequestBody String alert,
                            @RequestHeader(name = "X-Alerts-Token", required = false) String token,
                            HttpServletRequest request) {
        ResponseEntity<ErrorResponse> rejected = check(stationId, token, request);
        if (rejected != null) {
            return rejected;
        }
        return central.put("/internal/alerts/" + stationId, alert, clientIp(request));
    }

    @DeleteMapping("/alerts/{stationId}")
    ResponseEntity<?> cancel(@PathVariable String stationId,
                             @RequestHeader(name = "X-Alerts-Token", required = false) String token,
                             HttpServletRequest request) {
        ResponseEntity<ErrorResponse> rejected = check(stationId, token, request);
        if (rejected != null) {
            return rejected;
        }
        return central.delete("/internal/alerts/" + stationId, clientIp(request));
    }

    /** Null si la petición se puede reenviar; si no, la respuesta de error. */
    private ResponseEntity<ErrorResponse> check(String stationId, String token, HttpServletRequest request) {
        if (!isValidToken(token)) {
            log.warn("Rejected {} {} from {}: missing or wrong X-Alerts-Token", request.getMethod(),
                    request.getRequestURI(), clientIp(request));
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new ErrorResponse("Falta el token de WM_W o no es correcto"));
        }
        // El id va dentro de la ruta interna: solo letras, números y guiones, para que no lleve a otra ruta.
        if (!stationId.matches("[A-Za-z0-9-]{1,20}")) {
            return ResponseEntity.badRequest().body(new ErrorResponse("Id de estación no válido"));
        }
        return null;
    }

    private boolean isValidToken(String token) {
        if (alertsToken == null || alertsToken.isBlank() || token == null) {
            return false;
        }
        // Comparación en tiempo constante, como en WM_Central.
        return MessageDigest.isEqual(alertsToken.getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8));
    }

    private static String clientIp(HttpServletRequest request) {
        return ClientAddress.of(request.getHeader("X-Real-IP"), request.getHeader("X-Forwarded-For"),
                request.getRemoteAddr());
    }
}
