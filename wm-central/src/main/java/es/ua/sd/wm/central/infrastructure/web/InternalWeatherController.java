package es.ua.sd.wm.central.infrastructure.web;

import es.ua.sd.wm.central.application.WeatherAlerts;
import es.ua.sd.wm.common.weather.WeatherReading;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API interna para API_Central: las lecturas y las alertas del clima que envía WM_W. Solo responde
 * con el token interno; API_Central ya ha comprobado el token de alertas de WM_W.
 */
@RestController
@RequestMapping("/internal")
class InternalWeatherController {

    /** Cuerpo de una alerta: el motivo, por ejemplo "helada en Alicante,ES (-2.0 ºC)". */
    record AlertRequest(String reason) {
    }

    // Los motivos se guardan en la auditoría: se recortan para que nadie la llene de texto.
    private static final int MAX_REASON_LENGTH = 200;

    private final WeatherAlerts weather;

    InternalWeatherController(WeatherAlerts weather) {
        this.weather = weather;
    }

    /** 204 si se guarda; 404 si la estación no existe; 400 si el id no coincide con el de la lectura. */
    @PutMapping("/weather/{stationId}")
    ResponseEntity<String> reading(@PathVariable String stationId, @RequestBody WeatherReading reading,
                                   HttpServletRequest request) {
        if (!stationId.equals(reading.stationId())) {
            return ResponseEntity.badRequest().body("The station id of the reading does not match the URL");
        }
        boolean known = weather.readingReceived(reading, ClientIp.ofInternalCall(request));
        return known ? ResponseEntity.noContent().build() : unknown(stationId);
    }

    /** 204 si se aplica (o ya estaba); 404 si la estación no existe. */
    @PutMapping("/alerts/{stationId}")
    ResponseEntity<String> alert(@PathVariable String stationId, @RequestBody AlertRequest body,
                                 HttpServletRequest request) {
        String reason = body.reason() == null || body.reason().isBlank() ? "mal tiempo" : body.reason().trim();
        if (reason.length() > MAX_REASON_LENGTH) {
            reason = reason.substring(0, MAX_REASON_LENGTH);
        }
        boolean known = weather.alert(stationId, reason, ClientIp.ofInternalCall(request));
        return known ? ResponseEntity.noContent().build() : unknown(stationId);
    }

    /** 204 si se cancela (o no había alerta); 404 si la estación no existe. */
    @DeleteMapping("/alerts/{stationId}")
    ResponseEntity<String> cancel(@PathVariable String stationId, HttpServletRequest request) {
        boolean known = weather.cancel(stationId, ClientIp.ofInternalCall(request));
        return known ? ResponseEntity.noContent().build() : unknown(stationId);
    }

    private static ResponseEntity<String> unknown(String stationId) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Unknown station " + stationId);
    }
}
