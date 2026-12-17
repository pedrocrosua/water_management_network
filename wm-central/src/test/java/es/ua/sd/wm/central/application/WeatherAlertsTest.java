package es.ua.sd.wm.central.application;

import static org.assertj.core.api.Assertions.assertThat;

import es.ua.sd.wm.central.application.port.out.StationRepository;
import es.ua.sd.wm.central.domain.AuditAction;
import es.ua.sd.wm.central.domain.AuditEvent;
import es.ua.sd.wm.central.domain.Station;
import es.ua.sd.wm.common.model.StationState;
import es.ua.sd.wm.common.weather.WeatherReading;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Test unitario de las alertas del clima: dobles en memoria en lugar de SQLite. */
class WeatherAlertsTest {

    private final InMemoryAudit auditEvents = new InMemoryAudit();
    private StationRegistry registry;
    private WeatherAlerts weather;

    @BeforeEach
    void setUp() {
        InMemoryStations repository = new InMemoryStations();
        repository.save(Station.register("WS-01", "Parque de Canalejas"));
        repository.save(Station.register("WS-02", "Jardines de Elche"));
        registry = new StationRegistry(repository, List.of());
        weather = new WeatherAlerts(registry, new AuditLog(auditEvents));
        registry.connect("WS-01");
        registry.connect("WS-02");
    }

    @Test
    void anAvailableStationTurnsOrangeAndTheRepeatedAlertIsAuditedOnlyOnce() {
        weather.alert("WS-01", "helada en Teruel,ES (-3.0 ºC)", "10.0.0.5");
        weather.alert("WS-01", "helada en Teruel,ES (-3.0 ºC)", "10.0.0.5"); // WM_W lo repite cada 4 s

        Station station = registry.find("WS-01").orElseThrow();
        assertThat(station.state()).isEqualTo(StationState.OUT_OF_SERVICE);
        assertThat(station.outOfServiceReason()).isEqualTo("WEATHER");
        assertThat(actions()).containsExactly(AuditAction.WEATHER_ALERT);
        AuditEvent event = auditEvents.events.get(0);
        assertThat(event.actor()).isEqualTo("WM_W");
        assertThat(event.ip()).isEqualTo("10.0.0.5");
        assertThat(event.detail()).contains("WS-01", "helada");
    }

    @Test
    void anIrrigatingStationFinishesItsIrrigationAndThenTurnsOrange() {
        registry.startIrrigation("WS-01");

        weather.alert("WS-01", "lluvia en Alicante,ES", "10.0.0.5");
        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.IRRIGATING);

        registry.endIrrigation("WS-01");
        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.OUT_OF_SERVICE);
    }

    @Test
    void whenTheAlertIsCancelledTheStationIsGreenAgainUnlessItIsBlocked() {
        registry.block("WS-02");
        weather.alert("WS-01", "lluvia", "10.0.0.5");
        weather.alert("WS-02", "lluvia", "10.0.0.5");

        weather.cancel("WS-01", "10.0.0.5");
        weather.cancel("WS-01", "10.0.0.5"); // repetido: no cambia nada
        weather.cancel("WS-02", "10.0.0.5");

        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.AVAILABLE);
        Station blocked = registry.find("WS-02").orElseThrow();
        assertThat(blocked.state()).isEqualTo(StationState.OUT_OF_SERVICE);
        assertThat(blocked.outOfServiceReason()).isEqualTo("BLOCKED");
        assertThat(actions()).containsExactly(AuditAction.WEATHER_ALERT, AuditAction.WEATHER_ALERT,
                AuditAction.WEATHER_ALERT_CANCELLED, AuditAction.WEATHER_ALERT_CANCELLED);
    }

    @Test
    void unknownStationsAreRejectedAndOnlyTheLatestReadingIsKept() {
        assertThat(weather.alert("WS-99", "lluvia", "10.0.0.5")).isFalse();
        assertThat(weather.readingReceived(reading("WS-99", 20.0), "10.0.0.5")).isFalse();

        assertThat(weather.readingReceived(reading("WS-01", 12.0), "10.0.0.5")).isTrue();
        assertThat(weather.readingReceived(reading("WS-01", -1.0), "10.0.0.5")).isTrue();

        assertThat(weather.latestReadings()).extracting(WeatherReading::temperature).containsExactly(-1.0);
        assertThat(auditEvents.events).isEmpty();
    }

    @Test
    void aWeatherErrorIsAuditedOnceAndAgainOnlyWhenItChanges() {
        weather.readingReceived(weatherError("WS-01", "OpenWeather no responde"), "10.0.0.9");
        weather.readingReceived(weatherError("WS-01", "OpenWeather no responde"), "10.0.0.9");

        assertThat(actions()).containsExactly(AuditAction.ERROR);
        AuditEvent error = auditEvents.events.get(0);
        assertThat(error.actor()).isEqualTo("WM_W");
        assertThat(error.ip()).isEqualTo("10.0.0.9");
        assertThat(error.detail()).isEqualTo("Imposible acceder al clima de WS-01 (Alicante,ES): OpenWeather no responde");

        // Otro error, una lectura buena y el mismo error otra vez: se auditan los dos errores, no la lectura.
        weather.readingReceived(weatherError("WS-01", "OpenWeather no acepta la API key"), "10.0.0.9");
        weather.readingReceived(reading("WS-01", 12.0), "10.0.0.9");
        weather.readingReceived(weatherError("WS-01", "OpenWeather no acepta la API key"), "10.0.0.9");

        assertThat(actions()).containsExactly(AuditAction.ERROR, AuditAction.ERROR, AuditAction.ERROR);
    }

    @Test
    void aVeryLongWeatherErrorIsShortenedInTheAudit() {
        weather.readingReceived(weatherError("WS-01", "x".repeat(1000)), "10.0.0.9");

        assertThat(auditEvents.events.get(0).detail()).hasSizeLessThan(300);
    }

    private List<AuditAction> actions() {
        List<AuditAction> actions = new ArrayList<>();
        for (AuditEvent event : auditEvents.events) {
            actions.add(event.action());
        }
        return actions;
    }

    private static WeatherReading reading(String stationId, double temperature) {
        return new WeatherReading(stationId, "Alicante,ES", temperature, "Clear", temperature < 0,
                temperature + " ºC", "2026-12-11T10:00:00Z");
    }

    /** Lo que envía WM_W cuando no ha podido leer el tiempo: sin temperatura y con el error. */
    private static WeatherReading weatherError(String stationId, String message) {
        return new WeatherReading(stationId, "Alicante,ES", null, null, false, message, "2026-12-17T10:00:00Z");
    }

    private static final class InMemoryStations implements StationRepository {

        private final Map<String, Station> stations = new LinkedHashMap<>();

        @Override
        public List<Station> findAll() {
            return List.copyOf(stations.values());
        }

        @Override
        public void save(Station station) {
            stations.put(station.id(), station);
        }
    }
}
