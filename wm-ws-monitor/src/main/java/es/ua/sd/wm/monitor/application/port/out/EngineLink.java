package es.ua.sd.wm.monitor.application.port.out;

/** Enlace con el Engine de la estación para darle la clave de cifrado. No sabe que es un socket. */
public interface EngineLink {

    /** Le pasa la clave de la estación; también se la dará a un Engine que se conecte después. */
    void sendKey(String key);

    /** El Engine tiene que olvidar la clave: sin ella no riega ni habla con WM_Central. */
    void revokeKey();
}
