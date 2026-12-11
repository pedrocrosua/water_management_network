package es.ua.sd.wm.weather.infrastructure.config;

import es.ua.sd.wm.weather.application.WeatherFile;
import es.ua.sd.wm.weather.application.WeatherOffice;
import es.ua.sd.wm.weather.infrastructure.apicentral.HttpApiCentral;
import es.ua.sd.wm.weather.infrastructure.console.WeatherConsole;
import es.ua.sd.wm.weather.infrastructure.openweather.OpenWeatherClient;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.Scheduled;

/** Construye WM_W, hace una ronda cada 4 segundos y arranca su menú. */
@Configuration
class WeatherConfiguration {

    private final WeatherFile weatherFile;
    private final WeatherOffice weatherOffice;

    WeatherConfiguration(@Value("${weather.file}") String weatherFile,
                         @Value("${openweather.url}") String openWeatherUrl,
                         @Value("${api-central.url}") String apiCentralUrl) {
        this.weatherFile = new WeatherFile(Path.of(weatherFile));
        this.weatherOffice = new WeatherOffice(this.weatherFile, new OpenWeatherClient(openWeatherUrl),
                new HttpApiCentral(apiCentralUrl));
    }

    /** "Cada 4 segundos, se conectará a OPENWEATHER para consultar el clima" (enunciado). */
    @Scheduled(fixedRate = 4000)
    void checkTheWeather() {
        weatherOffice.checkAll();
    }

    /** El menú va en el hilo principal; las rondas, en el hilo de @Scheduled. */
    @Bean
    ApplicationRunner startMenu() {
        WeatherConsole console = new WeatherConsole(weatherOffice, weatherFile,
                new BufferedReader(new InputStreamReader(System.in)), System.out);
        return arguments -> console.run();
    }
}
