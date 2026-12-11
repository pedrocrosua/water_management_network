package es.ua.sd.wm.common.web;

/** La IP de quien hace una petición HTTP, para la auditoría. */
public final class ClientAddress {

    private ClientAddress() {
    }

    /**
     * En Railway las peticiones llegan a través de su proxy, que pone la IP real del cliente en
     * X-Real-IP (y sustituye cualquier copia que envíe el cliente). Si no está, se usa la primera
     * de X-Forwarded-For y, sin proxy (en local), la IP de la conexión.
     *
     * @param realIp        cabecera X-Real-IP; puede ser null
     * @param forwardedFor  cabecera X-Forwarded-For; puede ser null
     * @param remoteAddress IP de la conexión
     */
    public static String of(String realIp, String forwardedFor, String remoteAddress) {
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            return forwardedFor.split(",")[0].trim();
        }
        return remoteAddress;
    }

    /** True si el texto tiene forma de IPv4 o IPv6. Así no se guarda en la auditoría cualquier texto. */
    public static boolean looksLikeIp(String text) {
        return text != null && text.matches("[0-9A-Fa-f.:]{2,45}");
    }
}
