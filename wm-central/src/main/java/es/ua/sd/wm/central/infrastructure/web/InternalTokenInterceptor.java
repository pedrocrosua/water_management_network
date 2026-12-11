package es.ua.sd.wm.central.infrastructure.web;

import es.ua.sd.wm.central.application.AuditLog;
import es.ua.sd.wm.central.domain.AuditAction;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Protege la API interna (/internal/**): solo responde si la petición trae en la cabecera
 * X-Internal-Token el mismo token que tiene configurado WM_Central (variable INTERNAL_TOKEN).
 * Lo conocen WM_Registry y API_Central. Sin token configurado, la API interna queda cerrada.
 */
@Component
class InternalTokenInterceptor implements HandlerInterceptor {

    private final String expectedToken;
    private final AuditLog audit;

    InternalTokenInterceptor(@Value("${internal.token}") String expectedToken, AuditLog audit) {
        this.expectedToken = expectedToken;
        this.audit = audit;
    }

    /** Spring lo llama antes de cada petición a /internal/**. Devolver false corta la petición. */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if (isValid(request.getHeader("X-Internal-Token"))) {
            return true;
        }
        audit.record("Desconocido", ClientIp.of(request), AuditAction.ACCESS_DENIED,
                "API interna sin token válido: " + request.getMethod() + " " + request.getRequestURI());
        response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Missing or invalid internal token");
        return false;
    }

    private boolean isValid(String token) {
        if (expectedToken == null || expectedToken.isBlank() || token == null) {
            return false;
        }
        // Comparación en tiempo constante, como con las claves.
        return MessageDigest.isEqual(expectedToken.getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8));
    }
}
