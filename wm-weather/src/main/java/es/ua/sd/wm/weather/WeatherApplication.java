package es.ua.sd.wm.weather;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * WM_W, la oficina del clima: cada 4 segundos consulta en OpenWeather el tiempo de la ciudad de
 * cada estación y avisa a WM_Central, a través de API_Central, si hay helada o lluvia.
 */
@SpringBootApplication
@EnableScheduling
public class WeatherApplication {

    public static void main(String[] args) {
        SpringApplication.run(WeatherApplication.class, args);
    }
}
