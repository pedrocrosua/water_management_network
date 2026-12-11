package es.ua.sd.wm.weather.infrastructure.openweather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import es.ua.sd.wm.weather.application.port.out.WeatherUnavailableException;
import es.ua.sd.wm.weather.domain.CityWeather;
import org.junit.jupiter.api.Test;

/** Lectura de la respuesta de "Current weather data", como la del enunciado. */
class OpenWeatherClientTest {

    @Test
    void readsTheTemperatureAndTheWeatherOfTheAnswer() throws Exception {
        String answer = """
                {"coord":{"lon":-0.4815,"lat":38.3452},
                 "weather":[{"id":500,"main":"Rain","description":"lluvia ligera","icon":"10d"}],
                 "base":"stations",
                 "main":{"temp":11.36,"feels_like":10.53,"temp_min":10.2,"temp_max":12.4,"pressure":1012,"humidity":80},
                 "visibility":10000,"wind":{"speed":4.12,"deg":80},"clouds":{"all":75},"dt":1733900000,
                 "sys":{"country":"ES","sunrise":1733900000,"sunset":1733930000},
                 "timezone":3600,"id":2521978,"name":"Alicante","cod":200}
                """;

        CityWeather weather = OpenWeatherClient.parse("Alicante,ES", answer);

        assertThat(weather).isEqualTo(new CityWeather("Alicante,ES", 11.36, "Rain", "lluvia ligera"));
    }

    @Test
    void anAnswerWithoutTemperatureIsAnError() {
        assertThatThrownBy(() -> OpenWeatherClient.parse("Alicante,ES", "{\"weather\":[]}"))
                .isInstanceOf(WeatherUnavailableException.class);
        assertThatThrownBy(() -> OpenWeatherClient.parse("Alicante,ES", "not json"))
                .isInstanceOf(WeatherUnavailableException.class);
    }
}
