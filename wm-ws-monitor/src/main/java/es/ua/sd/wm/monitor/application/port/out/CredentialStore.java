package es.ua.sd.wm.monitor.application.port.out;

import java.util.Optional;

/** Dónde guarda el Monitor la authKey que le dio WM_Registry. */
public interface CredentialStore {

    /** La authKey, o vacío si la estación no está registrada. */
    Optional<String> loadAuthKey();

    void saveAuthKey(String authKey);

    void delete();
}
