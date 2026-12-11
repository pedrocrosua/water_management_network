package es.ua.sd.wm.weather.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WeatherFileTest {

    @TempDir
    Path folder;

    @Test
    void theFirstLineIsTheApiKeyAndEachStationHasItsCity() throws Exception {
        Path path = folder.resolve("weather.txt");
        Files.write(path, List.of("# comentario", "abc123", "TOKEN=secret", "WS-02=Elche,ES", " WS-01 = Alicante,ES ",
                "WS 03=Mal", "otra cosa"));

        WeatherSettings settings = new WeatherFile(path).load();

        assertThat(settings.apiKey()).isEqualTo("abc123");
        assertThat(settings.alertsToken()).isEqualTo("secret");
        assertThat(settings.cities()).containsExactly(Map.entry("WS-01", "Alicante,ES"), Map.entry("WS-02", "Elche,ES"));
    }

    @Test
    void theMenuChangesACityOrTheKeyAndKeepsTheRest() throws Exception {
        Path path = folder.resolve("weather.txt");
        Files.write(path, List.of("abc123", "TOKEN=secret", "WS-01=Alicante,ES"));
        WeatherFile file = new WeatherFile(path);

        file.changeCity("WS-01", "Teruel,ES");
        file.changeCity("WS-05", "Madrid,ES");
        file.changeApiKey("new-key");

        WeatherSettings settings = file.load();
        assertThat(settings.apiKey()).isEqualTo("new-key");
        assertThat(settings.alertsToken()).isEqualTo("secret");
        assertThat(settings.cities()).containsExactly(Map.entry("WS-01", "Teruel,ES"), Map.entry("WS-05", "Madrid,ES"));
    }

    @Test
    void invalidStationIdsCitiesOrKeysAreRejected() {
        WeatherFile file = new WeatherFile(folder.resolve("weather.txt"));

        assertThatThrownBy(() -> file.changeCity("WS 01", "Alicante,ES")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> file.changeCity("WS-01", "")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> file.changeApiKey("a b")).isInstanceOf(IllegalArgumentException.class);
    }
}
