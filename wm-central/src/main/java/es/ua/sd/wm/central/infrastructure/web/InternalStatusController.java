package es.ua.sd.wm.central.infrastructure.web;

import es.ua.sd.wm.central.application.AuditLog;
import es.ua.sd.wm.central.application.IrrigationService;
import es.ua.sd.wm.central.application.StationAuthenticator;
import es.ua.sd.wm.central.application.StationRegistry;
import es.ua.sd.wm.central.application.WeatherAlerts;
import es.ua.sd.wm.central.application.port.out.CredentialRepository;
import es.ua.sd.wm.central.application.port.out.OperatorRepository;
import es.ua.sd.wm.central.domain.AuditEvent;
import es.ua.sd.wm.central.domain.OngoingIrrigation;
import es.ua.sd.wm.central.domain.Operator;
import es.ua.sd.wm.central.domain.Station;
import es.ua.sd.wm.common.event.IrrigationRequest;
import es.ua.sd.wm.common.weather.WeatherReading;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * API interna para API_Central: lo que muestra el Front (estaciones, operarios, riegos en curso,
 * eventos de la auditoría y clima). Solo responde con el token interno ({@link InternalTokenInterceptor}).
 */
@RestController
@RequestMapping("/internal")
class InternalStatusController {

    /**
     * Una estación para el Front. "registered": tiene credenciales de WM_Registry; "blocked": la
     * bloqueó WM_Central; "keyFingerprint": la huella de su clave activa, nunca la clave;
     * "credentialsExpireAt": cuándo caducan sus credenciales (null si no está registrada).
     */
    record StationStatus(String id, String location, String state, String outOfServiceReason, boolean registered,
                         boolean blocked, boolean keyRevoked, boolean weatherAlert, String keyFingerprint,
                         String credentialsExpireAt) {
    }

    /** Un riego en marcha, con lo regado hasta ahora. */
    record IrrigationStatus(String requestId, String stationId, String operatorId, String source, int limitSeconds,
                            String startedAt, double litres, long seconds) {
    }

    private static final int DEFAULT_EVENTS = 50;
    private static final int MAX_EVENTS = 200;

    private final StationRegistry stations;
    private final CredentialRepository credentials;
    private final StationAuthenticator authenticator;
    private final OperatorRepository operators;
    private final IrrigationService irrigations;
    private final AuditLog audit;
    private final WeatherAlerts weather;

    InternalStatusController(StationRegistry stations, CredentialRepository credentials,
                             StationAuthenticator authenticator, OperatorRepository operators,
                             IrrigationService irrigations, AuditLog audit, WeatherAlerts weather) {
        this.stations = stations;
        this.credentials = credentials;
        this.authenticator = authenticator;
        this.operators = operators;
        this.irrigations = irrigations;
        this.audit = audit;
        this.weather = weather;
    }

    @GetMapping("/stations")
    List<StationStatus> stations() {
        List<StationStatus> result = new ArrayList<>();
        for (Station station : stations.findAll()) {
            String credentialsExpireAt = null;
            Optional<Instant> expiresAt = authenticator.credentialsExpireAt(station.id());
            if (expiresAt.isPresent()) {
                credentialsExpireAt = expiresAt.get().toString();
            }
            result.add(new StationStatus(station.id(), station.location(), station.state().name(),
                    station.outOfServiceReason(), credentials.find(station.id()).isPresent(), station.outOfService(),
                    station.keyRevoked(), station.weatherAlert(),
                    authenticator.keyFingerprint(station.id()).orElse(null), credentialsExpireAt));
        }
        return result;
    }

    @GetMapping("/operators")
    List<Operator> operators() {
        return operators.findAll();
    }

    @GetMapping("/irrigations")
    List<IrrigationStatus> irrigations() {
        List<IrrigationStatus> result = new ArrayList<>();
        for (OngoingIrrigation irrigation : irrigations.ongoingIrrigations()) {
            IrrigationRequest request = irrigation.request();
            result.add(new IrrigationStatus(request.requestId(), request.stationId(), request.operatorId(),
                    request.source().name(), request.limitSeconds(), irrigation.startedAt().toString(),
                    irrigation.litres(), irrigation.seconds()));
        }
        return result;
    }

    /** Los últimos eventos de la auditoría, del más nuevo al más antiguo (50 si no se dice cuántos). */
    @GetMapping("/events")
    List<AuditEvent> events(@RequestParam(defaultValue = "50") int limit) {
        if (limit < 1 || limit > MAX_EVENTS) {
            limit = DEFAULT_EVENTS;
        }
        return audit.latest(limit);
    }

    @GetMapping("/weather")
    List<WeatherReading> weather() {
        return weather.latestReadings();
    }
}
