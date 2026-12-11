package es.ua.sd.wm.central.domain;

import es.ua.sd.wm.common.model.StationState;
import es.ua.sd.wm.common.validation.Validator;

/**
 * Una Watering Station tal como la conoce WM_Central.
 *
 * @param id           id único, por ejemplo "WS-01"
 * @param location     parque o jardín donde está instalada
 * @param state        estado actual; solo lo decide WM_Central
 * @param outOfService true si WM_Central la bloqueó; se conserva al reiniciar
 * @param keyRevoked   true si WM_Central revocó su clave y su Monitor aún no se ha vuelto a
 *                     autenticar; no se guarda en la base de datos
 */
public record Station(String id, String location, StationState state, boolean outOfService, boolean keyRevoked) {

    public Station {
        Validator.requireNonEmpty(id, "Station id");
        Validator.requireNonEmpty(location, "Location");
        Validator.requireNonNull(state, "State");
    }

    /** Una estación con su clave en vigor, que es lo normal (y lo que se lee de la base de datos). */
    public Station(String id, String location, StationState state, boolean outOfService) {
        this(id, location, state, outOfService, false);
    }

    /** Una estación que WM_Central no había visto nunca. Está desconectada hasta que conecte su Monitor. */
    public static Station register(String id, String location) {
        return new Station(id, location, StationState.DISCONNECTED, false);
    }

    /** Su Monitor se ha autenticado: acaba de recibir una clave en vigor, así que ya no está revocada. */
    public Station connected() {
        return new Station(id, location, state, outOfService, false).ready();
    }

    /** Su Monitor ya no está: WM_Central no puede saber su estado real. */
    public Station disconnected() {
        return withState(StationState.DISCONNECTED);
    }

    /** Su Engine abrió la válvula. Solo empieza a regar una estación disponible. */
    public Station irrigating() {
        return state == StationState.AVAILABLE ? withState(StationState.IRRIGATING) : this;
    }

    /** Su Engine cerró la válvula. Solo cambia la estación que estaba regando. */
    public Station irrigationEnded() {
        return state == StationState.IRRIGATING ? ready() : this;
    }

    /** Su Engine avisó de una avería: rojo en el panel. */
    public Station leaking() {
        return withState(StationState.LEAK);
    }

    /** La avería está reparada. Solo cambia la estación que tenía la fuga. */
    public Station leakCleared() {
        return state == StationState.LEAK ? ready() : this;
    }

    /**
     * WM_Central la bloquea: se ve naranja ("Fuera de Servicio") y no admite riegos.
     * Si está desconectada o con una fuga se queda así; el naranja se verá al conectar o al reparar.
     */
    public Station blocked() {
        StationState newState = state;
        if (state == StationState.AVAILABLE || state == StationState.IRRIGATING) {
            newState = StationState.OUT_OF_SERVICE;
        }
        return new Station(id, location, newState, true, keyRevoked);
    }

    /** WM_Central la vuelve a activar: verde otra vez si estaba fuera de servicio y no le falta la clave. */
    public Station activated() {
        Station active = new Station(id, location, state, false, keyRevoked);
        return state == StationState.OUT_OF_SERVICE ? active.ready() : active;
    }

    /**
     * WM_Central revoca su clave ("Restaurar clave"): naranja hasta que su Monitor se vuelva a
     * autenticar y reciba una nueva. Si está desconectada, sigue gris.
     */
    public Station revoked() {
        StationState newState = state == StationState.DISCONNECTED ? state : StationState.OUT_OF_SERVICE;
        return new Station(id, location, newState, outOfService, true);
    }

    /** La estación ha enviado dónde está instalada. */
    public Station locatedAt(String newLocation) {
        return new Station(id, newLocation, state, outOfService, keyRevoked);
    }

    /** Lista para regar: disponible, o fuera de servicio si está bloqueada o sin clave. */
    private Station ready() {
        boolean stopped = outOfService || keyRevoked;
        return withState(stopped ? StationState.OUT_OF_SERVICE : StationState.AVAILABLE);
    }

    /** La misma estación con otro estado. Los records no se modifican: se crea uno nuevo. */
    private Station withState(StationState newState) {
        return new Station(id, location, newState, outOfService, keyRevoked);
    }
}
