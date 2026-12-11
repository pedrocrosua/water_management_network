package es.ua.sd.wm.registry.central;

import es.ua.sd.wm.common.model.RegistrationResult;
import es.ua.sd.wm.common.model.UnregistrationResult;
import java.util.Optional;

/**
 * Lo que WM_Registry necesita de WM_Central: guardar o borrar las credenciales de una estación.
 * Si WM_Central no responde, los métodos lanzan {@link CentralUnavailableException}.
 */
public interface CentralRegistrations {

    /** Da de alta la estación con la authKey que se acaba de generar. */
    RegistrationResult register(String stationId, String location, String authKey, String clientIp);

    /** Da de baja la estación; WM_Central comprueba que la authKey es la suya. */
    UnregistrationResult unregister(String stationId, String authKey, String clientIp);

    /** El registro de la estación en JSON, o vacío si no está registrada. */
    Optional<String> find(String stationId);
}
