package es.ua.sd.wm.monitor.application;

import es.ua.sd.wm.monitor.application.port.out.CredentialStore;
import java.util.Optional;

/** La authKey en memoria, en lugar del fichero. */
class InMemoryCredentials implements CredentialStore {

    volatile String authKey;

    @Override
    public Optional<String> loadAuthKey() {
        return Optional.ofNullable(authKey);
    }

    @Override
    public void saveAuthKey(String newAuthKey) {
        authKey = newAuthKey;
    }

    @Override
    public void delete() {
        authKey = null;
    }
}
