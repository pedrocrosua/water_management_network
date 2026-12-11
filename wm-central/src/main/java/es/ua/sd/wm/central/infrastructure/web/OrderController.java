package es.ua.sd.wm.central.infrastructure.web;

import es.ua.sd.wm.central.application.AuditLog;
import es.ua.sd.wm.central.application.CentralOrders;
import es.ua.sd.wm.central.domain.AuditAction;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Órdenes del panel (CU-10 y CU-11). Con stationId la orden es para esa estación; sin él, para
 * todas. Responde con un texto corto que el panel muestra tal cual.
 */
@RestController
@RequestMapping("/api/orders")
class OrderController {

    /** Quién da las órdenes, para la auditoría. */
    private static final String PANEL = "Panel WM_Central";

    private final CentralOrders orders;
    private final AuditLog audit;

    OrderController(CentralOrders orders, AuditLog audit) {
        this.orders = orders;
        this.audit = audit;
    }

    @PostMapping("/irrigate")
    String irrigate(@RequestParam(required = false) String stationId, @RequestParam int seconds) {
        if (stationId == null) {
            int asked = orders.irrigateAll(seconds);
            return "Riego pedido en " + asked + " estaciones disponibles (" + seconds + " s)";
        }
        orders.irrigate(stationId, seconds);
        return "Riego pedido en " + stationId + " (" + seconds + " s)";
    }

    @PostMapping("/block")
    String block(@RequestParam(required = false) String stationId, HttpServletRequest request) {
        if (stationId == null) {
            int blocked = orders.blockAll();
            audit.record(PANEL, ClientIp.of(request), AuditAction.BLOCKED, "Todas las estaciones (" + blocked + ")");
            return blocked + " estaciones bloqueadas";
        }
        orders.block(stationId);
        audit.record(PANEL, ClientIp.of(request), AuditAction.BLOCKED, stationId);
        return stationId + " bloqueada";
    }

    @PostMapping("/activate")
    String activate(@RequestParam(required = false) String stationId, HttpServletRequest request) {
        if (stationId == null) {
            int activated = orders.activateAll();
            audit.record(PANEL, ClientIp.of(request), AuditAction.ACTIVATED, "Todas las estaciones (" + activated + ")");
            return activated + " estaciones activadas";
        }
        orders.activate(stationId);
        audit.record(PANEL, ClientIp.of(request), AuditAction.ACTIVATED, stationId);
        return stationId + " activada";
    }

    /**
     * «Restaurar clave»: WM_Central revoca la clave de la estación, que queda en naranja hasta que
     * su Monitor se vuelva a autenticar y reciba una nueva.
     */
    @PostMapping("/revoke-key")
    String revokeKey(@RequestParam String stationId, HttpServletRequest request) {
        orders.revokeKey(stationId);
        audit.record(PANEL, ClientIp.of(request), AuditAction.KEY_REVOKED, stationId);
        return "Clave de " + stationId + " revocada: tiene que volver a autenticarse";
    }

    /** Estación desconocida o segundos no válidos: 400 con el motivo. */
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<String> rejectOrder(IllegalArgumentException error) {
        return ResponseEntity.badRequest().body(error.getMessage());
    }
}
