package es.ua.sd.wm.weather.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** La regla del enunciado: alerta si la temperatura baja de 0 ºC o si llueve. */
class CityWeatherTest {

    @Test
    void belowZeroIsAFrostAlert() {
        assertThat(new CityWeather("Teruel,ES", -0.5, "Clear", "cielo claro").alertReason())
                .isEqualTo("helada en Teruel,ES (-0.5 ºC)");
    }

    @Test
    void rainDrizzleThunderstormOrSnowAreAnAlert() {
        for (String condition : new String[] {"Rain", "Drizzle", "Thunderstorm", "Snow"}) {
            assertThat(new CityWeather("Alicante,ES", 12.0, condition, "lluvia").alertReason())
                    .isEqualTo("mal tiempo en Alicante,ES (lluvia)");
        }
    }

    @Test
    void zeroDegreesWithoutRainIsGoodWeather() {
        CityWeather weather = new CityWeather("Alicante,ES", 0.0, "Clouds", "nubes");

        assertThat(weather.alertReason()).isNull();
        assertThat(weather.summary()).isEqualTo("0.0 ºC, nubes");
    }
}
