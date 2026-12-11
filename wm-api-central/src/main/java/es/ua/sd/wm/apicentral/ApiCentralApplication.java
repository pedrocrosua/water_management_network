package es.ua.sd.wm.apicentral;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * API_Central: la API REST pública de WM_Central. La usan el Front, para ver el estado, y WM_W,
 * para enviar el tiempo y las alertas. No guarda nada: cada petición se la pasa a WM_Central por
 * su API interna. Si API_Central se cae, el resto del sistema sigue funcionando.
 */
@SpringBootApplication
public class ApiCentralApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApiCentralApplication.class, args);
    }
}
