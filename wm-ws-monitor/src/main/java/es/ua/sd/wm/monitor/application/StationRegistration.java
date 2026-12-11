package es.ua.sd.wm.monitor.application;

import es.ua.sd.wm.monitor.application.port.out.CredentialStore;
import es.ua.sd.wm.monitor.application.port.out.RegistryClient;
import es.ua.sd.wm.monitor.application.port.out.RegistryClient.RegistryException;
import es.ua.sd.wm.monitor.domain.StationIdentity;
import java.util.Optional;

/**
 * Alta y baja de la estación en WM_Registry (opciones 1 y 2 del menú). La authKey que entrega
 * WM_Registry se guarda para autenticarse en WM_Central.
 */
public class StationRegistration {

    private final StationIdentity station;
    private final RegistryClient registry;
    private final CredentialStore credentials;
    private final StationMonitor monitor;

    public StationRegistration(StationIdentity station, RegistryClient registry, CredentialStore credentials,
                               StationMonitor monitor) {
        this.station = station;
        this.registry = registry;
        this.credentials = credentials;
        this.monitor = monitor;
    }

    /** Alta. Devuelve el texto para el usuario. */
    public String signUp() {
        if (credentials.loadAuthKey().isPresent()) {
            return "The station is already registered: choose 3 to authenticate";
        }
        try {
            String authKey = registry.signUp(station);
            credentials.saveAuthKey(authKey);
            return "Station " + station.id() + " registered in WM_Registry. Choose 3 to authenticate in WM_Central";
        } catch (RegistryException failed) {
            return "Sign-up failed: " + failed.getMessage();
        }
    }

    /** Baja: primero se desconecta de WM_Central, después se borra en WM_Registry y aquí. */
    public String signOff() {
        Optional<String> authKey = credentials.loadAuthKey();
        if (authKey.isEmpty()) {
            return "The station is not registered";
        }
        monitor.disconnect();
        try {
            boolean wasRegistered = registry.signOff(station.id(), authKey.get());
            credentials.delete();
            monitor.forgetKey();
            if (!wasRegistered) {
                return "WM_Registry did not know the station; its local credentials are deleted";
            }
            return "Station " + station.id() + " signed off from WM_Registry";
        } catch (RegistryException failed) {
            return "Sign-off failed: " + failed.getMessage() + ". Choose 3 to authenticate again";
        }
    }
}
