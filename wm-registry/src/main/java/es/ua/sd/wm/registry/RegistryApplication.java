package es.ua.sd.wm.registry;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * WM_Registry: las estaciones se dan de alta y de baja aquí, por HTTPS, y reciben su authKey.
 * No guarda nada: las credenciales las guarda WM_Central, que es quien autentica a las estaciones.
 */
@SpringBootApplication
public class RegistryApplication {

    public static void main(String[] args) {
        SpringApplication.run(RegistryApplication.class, args);
    }
}
