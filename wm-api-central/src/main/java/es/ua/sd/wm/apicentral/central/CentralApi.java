package es.ua.sd.wm.apicentral.central;

import org.springframework.http.ResponseEntity;

/**
 * La API interna de WM_Central. Cada método devuelve lo que contesta WM_Central (código y JSON),
 * o lanza {@link CentralUnavailableException} si WM_Central no contesta.
 */
public interface CentralApi {

    /** GET de una ruta interna, por ejemplo /internal/stations. */
    ResponseEntity<String> get(String path);

    /** PUT de una ruta interna con un JSON. clientIp es quien hizo la petición, para la auditoría. */
    ResponseEntity<String> put(String path, String json, String clientIp);

    /** DELETE de una ruta interna. clientIp es quien hizo la petición, para la auditoría. */
    ResponseEntity<String> delete(String path, String clientIp);
}
