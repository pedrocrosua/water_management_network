package es.ua.sd.wm.front;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * WM_Front: sirve la página pública de monitorización. No tiene datos propios: el navegador se
 * los pide a API_Central cada 2 segundos. Si API_Central se cae, la página lo muestra.
 */
@SpringBootApplication
public class FrontApplication {

    public static void main(String[] args) {
        SpringApplication.run(FrontApplication.class, args);
    }
}
