package es.ua.sd.wm.central.infrastructure.web;

import jakarta.servlet.http.HttpServletRequest;

/** La IP de quien hace una petición HTTP, para la auditoría. */
final class ClientIp {

    private ClientIp() {
    }

    /**
     * En Railway la petición llega a través de su proxy, que añade la IP real del cliente al final
     * de la cabecera X-Forwarded-For. Se toma la última: las anteriores las puede inventar el cliente.
     * Sin proxy (en local), es la IP de la conexión.
     */
    static String of(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            String[] addresses = forwarded.split(",");
            return addresses[addresses.length - 1].trim();
        }
        return request.getRemoteAddr();
    }
}
