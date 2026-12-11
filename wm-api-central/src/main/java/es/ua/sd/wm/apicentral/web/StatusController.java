package es.ua.sd.wm.apicentral.web;

import es.ua.sd.wm.apicentral.central.CentralApi;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Consultas para el Front: el estado de las estaciones, los operarios, los riegos en curso, los
 * últimos eventos de la auditoría y el clima. Son públicas, como el Front, y solo leen.
 */
@RestController
@RequestMapping("/api")
class StatusController {

    private final CentralApi central;

    StatusController(CentralApi central) {
        this.central = central;
    }

    /** Las estaciones: estado, si están registradas, alerta del clima y la huella de su clave (nunca la clave). */
    @GetMapping("/stations")
    ResponseEntity<String> stations() {
        return central.get("/internal/stations");
    }

    @GetMapping("/operators")
    ResponseEntity<String> operators() {
        return central.get("/internal/operators");
    }

    /** Los riegos en marcha ahora mismo. */
    @GetMapping("/irrigations")
    ResponseEntity<String> irrigations() {
        return central.get("/internal/irrigations");
    }

    /** Los últimos eventos de la auditoría (50 si no se dice cuántos; como mucho 200). */
    @GetMapping("/events")
    ResponseEntity<String> events(@RequestParam(defaultValue = "50") int limit) {
        return central.get("/internal/events?limit=" + limit);
    }

    /** La última lectura del tiempo de cada estación, tal como la envió WM_W. */
    @GetMapping("/weather")
    ResponseEntity<String> weather() {
        return central.get("/internal/weather");
    }
}
