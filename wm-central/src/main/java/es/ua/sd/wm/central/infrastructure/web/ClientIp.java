package es.ua.sd.wm.central.infrastructure.web;

import es.ua.sd.wm.common.web.ClientAddress;
import jakarta.servlet.http.HttpServletRequest;

/** La IP de quien hace una petición HTTP, para la auditoría. */
final class ClientIp {

    private ClientIp() {
    }

    /** Petición de un navegador: detrás del proxy de Railway la IP real llega en X-Real-IP. */
    static String of(HttpServletRequest request) {
        return ClientAddress.of(request.getHeader("X-Real-IP"), request.getHeader("X-Forwarded-For"),
                request.getRemoteAddr());
    }

    /**
     * Llamada de WM_Registry o API_Central a la API interna: el módulo pasa en X-Client-Ip la IP
     * de su cliente (la estación, WM_W...). Es fiable porque la llamada lleva el token interno.
     */
    static String ofInternalCall(HttpServletRequest request) {
        String clientIp = request.getHeader("X-Client-Ip");
        if (clientIp != null && !clientIp.isBlank()) {
            return clientIp;
        }
        return of(request);
    }
}
