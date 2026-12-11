package es.ua.sd.wm.central.infrastructure.web;

import es.ua.sd.wm.central.application.StationRegistrations;
import es.ua.sd.wm.central.application.StationRegistry;
import es.ua.sd.wm.central.domain.Station;
import es.ua.sd.wm.central.domain.StationCredentials;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;
import org.springframework.http.HttpStatus;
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
 * API interna para WM_Registry: alta, baja y consulta de estaciones. Solo responde a peticiones
 * con el token interno (lo comprueba {@link InternalTokenInterceptor}).
 */
@RestController
@RequestMapping("/internal/registrations")
class InternalRegistrationController {

    /** Cuerpo del alta: la ubicación de la estación y la authKey que generó WM_Registry. */
    record RegistrationRequest(String location, String authKey) {
    }

    /** Lo que se cuenta de una estación registrada. Nunca incluye la authKey. */
    record RegistrationView(String stationId, String location, String registeredAt) {
    }

    private final StationRegistrations registrations;
    private final StationRegistry stations;

    InternalRegistrationController(StationRegistrations registrations, StationRegistry stations) {
        this.registrations = registrations;
        this.stations = stations;
    }

    /** 201 si se da de alta; 409 si ya estaba registrada. */
    @PutMapping("/{stationId}")
    ResponseEntity<String> register(@PathVariable String stationId, @RequestBody RegistrationRequest body,
                                    HttpServletRequest request) {
        String ip = ClientIp.ofInternalCall(request);
        return switch (registrations.register(stationId, body.location(), body.authKey(), ip)) {
            case REGISTERED -> ResponseEntity.status(HttpStatus.CREATED).body("Registered");
            case ALREADY_REGISTERED -> ResponseEntity.status(HttpStatus.CONFLICT).body("Station already registered");
        };
    }

    /** 204 si se da de baja; 404 si no estaba registrada; 403 si la authKey no es la suya. */
    @DeleteMapping("/{stationId}")
    ResponseEntity<String> unregister(@PathVariable String stationId,
                                      @RequestHeader(name = "X-Auth-Key", required = false) String authKey,
                                      HttpServletRequest request) {
        String ip = ClientIp.ofInternalCall(request);
        return switch (registrations.unregister(stationId, authKey, ip)) {
            case UNREGISTERED -> ResponseEntity.noContent().build();
            case NOT_REGISTERED -> ResponseEntity.status(HttpStatus.NOT_FOUND).body("Station not registered");
            case WRONG_KEY -> ResponseEntity.status(HttpStatus.FORBIDDEN).body("Wrong auth key");
        };
    }

    /** 200 con los datos del registro; 404 si no está registrada. */
    @GetMapping("/{stationId}")
    ResponseEntity<RegistrationView> find(@PathVariable String stationId) {
        Optional<StationCredentials> credentials = registrations.find(stationId);
        if (credentials.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        String location = stations.find(stationId).map(Station::location).orElse("");
        return ResponseEntity.ok(new RegistrationView(stationId, location, credentials.get().registeredAt()));
    }

    /** Datos no válidos (id vacío, clave que no es AES-256...): 400 con el motivo. */
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<String> rejectInvalidData(IllegalArgumentException error) {
        return ResponseEntity.badRequest().body(error.getMessage());
    }
}
