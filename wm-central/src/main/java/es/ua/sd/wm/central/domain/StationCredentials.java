package es.ua.sd.wm.central.domain;

import es.ua.sd.wm.common.validation.Validator;

/**
 * Credenciales de una estación dada de alta en WM_Registry.
 *
 * @param stationId    id de la estación
 * @param authKey      clave AES-256 en Base64 que generó WM_Registry; con ella la estación
 *                     demuestra quién es al autenticarse en WM_Central
 * @param registeredAt fecha y hora del alta, ISO-8601 en UTC
 */
public record StationCredentials(String stationId, String authKey, String registeredAt) {

    public StationCredentials {
        Validator.requireNonEmpty(stationId, "Station id");
        Validator.requireNonEmpty(authKey, "Auth key");
        Validator.requireNonEmpty(registeredAt, "Registration time");
    }
}
