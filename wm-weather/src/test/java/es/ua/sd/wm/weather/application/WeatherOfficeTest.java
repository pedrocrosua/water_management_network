package es.ua.sd.wm.weather.application;

import static org.assertj.core.api.Assertions.assertThat;

import es.ua.sd.wm.common.weather.WeatherReading;
import es.ua.sd.wm.weather.application.port.out.ApiCentral;
import es.ua.sd.wm.weather.application.port.out.ApiCentralException;
import es.ua.sd.wm.weather.application.port.out.WeatherProvider;
import es.ua.sd.wm.weather.application.port.out.WeatherUnavailableException;
import es.ua.sd.wm.weather.domain.CityWeather;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Test unitario de las rondas: OpenWeather y API_Central se sustituyen por dobles. */
class WeatherOfficeTest {

    @TempDir
    Path folder;

    private final FakeOpenWeather openWeather = new FakeOpenWeather();
    private final RecordingApiCentral apiCentral = new RecordingApiCentral();
    private WeatherFile file;
    private WeatherOffice office;

    @BeforeEach
    void setUp() throws Exception {
        Path path = folder.resolve("weather.txt");
        Files.write(path, List.of("key-1", "TOKEN=secret", "WS-01=Teruel,ES", "WS-02=Alicante,ES"));
        file = new WeatherFile(path);
        office = new WeatherOffice(file, openWeather, apiCentral);
        openWeather.weatherByCity.put("Teruel,ES", new CityWeather("Teruel,ES", -3.0, "Clear", "cielo claro"));
        openWeather.weatherByCity.put("Alicante,ES", new CityWeather("Alicante,ES", 18.0, "Clear", "cielo claro"));
        openWeather.weatherByCity.put("Elche,ES", new CityWeather("Elche,ES", 15.0, "Rain", "lluvia ligera"));
    }

    @Test
    void frostRaisesTheAlertAndGoodWeatherCancelsItWithTheTokenOfTheFile() {
        office.checkAll();

        assertThat(apiCentral.calls).containsExactly(
                "reading WS-01 -3.0 alert=true", "alert WS-01 helada en Teruel,ES (-3.0 ºC)",
                "reading WS-02 18.0 alert=false", "cancel WS-02");
        assertThat(apiCentral.tokens).containsOnly("secret");
        assertThat(office.status()).hasSize(2);
        assertThat(office.status().get(0)).contains("WS-01", "ALERT");
    }

    @Test
    void everyRoundReadsTheFileAgainSoACityChangeAppliesWithoutRestarting() throws Exception {
        office.checkAll();
        apiCentral.calls.clear();

        file.changeCity("WS-02", "Elche,ES");
        office.checkAll();

        assertThat(apiCentral.calls).contains("alert WS-02 mal tiempo en Elche,ES (lluvia ligera)");
    }

    @Test
    void withoutWeatherDataTheAlertIsNotTouchedButTheProblemIsSent() {
        openWeather.weatherByCity.remove("Teruel,ES");

        office.checkAll();

        assertThat(apiCentral.calls).containsExactly(
                "reading WS-01 null alert=false", "reading WS-02 18.0 alert=false", "cancel WS-02");
        assertThat(apiCentral.messages.get(0)).isEqualTo("OpenWeather no encuentra la ciudad Teruel,ES");
    }

    @Test
    void ifApiCentralIsDownTheRoundStopsAndTheNextOneSendsEverythingAgain() {
        apiCentral.down = true;
        office.checkAll();
        assertThat(apiCentral.calls).isEmpty();
        assertThat(office.status()).containsExactly("API_Central does not answer (retrying every 4 s)");

        apiCentral.down = false;
        office.checkAll();
        assertThat(apiCentral.calls).hasSize(4);
    }

    @Test
    void stationsInTheSameCityShareOneQueryPerRound() throws Exception {
        file.changeCity("WS-02", "Teruel,ES");

        office.checkAll();

        assertThat(openWeather.queries).isEqualTo(1);
        assertThat(apiCentral.calls).contains("alert WS-01 helada en Teruel,ES (-3.0 ºC)",
                "alert WS-02 helada en Teruel,ES (-3.0 ºC)");
    }

    /** OpenWeather de mentira: conoce el tiempo de unas pocas ciudades. */
    private static final class FakeOpenWeather implements WeatherProvider {

        final Map<String, CityWeather> weatherByCity = new HashMap<>();
        int queries;

        @Override
        public CityWeather current(String city, String apiKey) throws WeatherUnavailableException {
            queries++;
            CityWeather weather = weatherByCity.get(city);
            if (weather == null) {
                throw new WeatherUnavailableException("OpenWeather no encuentra la ciudad " + city);
            }
            return weather;
        }
    }

    /** API_Central de mentira: apunta cada envío; si está caída, lo rechaza como lo haría la de verdad. */
    private static final class RecordingApiCentral implements ApiCentral {

        final List<String> calls = new ArrayList<>();
        final List<String> tokens = new ArrayList<>();
        final List<String> messages = new ArrayList<>();
        boolean down;

        @Override
        public void sendReading(WeatherReading reading, String token) throws ApiCentralException {
            record(token);
            calls.add("reading " + reading.stationId() + " " + reading.temperature() + " alert=" + reading.alert());
            messages.add(reading.message());
        }

        @Override
        public void sendAlert(String stationId, String reason, String token) throws ApiCentralException {
            record(token);
            calls.add("alert " + stationId + " " + reason);
        }

        @Override
        public void cancelAlert(String stationId, String token) throws ApiCentralException {
            record(token);
            calls.add("cancel " + stationId);
        }

        private void record(String token) throws ApiCentralException {
            if (down) {
                throw new ApiCentralException("API_Central does not answer", true);
            }
            tokens.add(token);
        }
    }
}
