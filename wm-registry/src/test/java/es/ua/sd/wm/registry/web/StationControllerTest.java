package es.ua.sd.wm.registry.web;

import es.ua.sd.wm.common.model.RegistrationResult;
import es.ua.sd.wm.common.model.UnregistrationResult;
import es.ua.sd.wm.common.security.MessageCipher;
import es.ua.sd.wm.registry.central.CentralRegistrations;
import es.ua.sd.wm.registry.central.CentralUnavailableException;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

/** Test unitario: WM_Central se sustituye por un doble que recuerda lo que recibe. */
class StationControllerTest {

    private final FakeCentral central = new FakeCentral();
    private final StationController controller = new StationController(central);

    @Test
    void signUpGeneratesAnAes256KeyAndGivesItToCentralAndToTheStation() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Real-IP", "88.1.2.3");

        ResponseEntity<?> response = controller.signUp("WS-04", new StationController.SignUpRequest(" Parque "), request);

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        StationController.SignUpResponse body = (StationController.SignUpResponse) response.getBody();
        assertThat(body.authKey()).isEqualTo(central.lastAuthKey);
        assertThat(body.location()).isEqualTo("Parque");
        MessageCipher.requireValidKey(body.authKey()); // no lanza: es AES-256
        assertThat(central.lastClientIp).isEqualTo("88.1.2.3");
    }

    @Test
    void aStationAlreadyRegisteredGetsAConflict() {
        central.registration = RegistrationResult.ALREADY_REGISTERED;

        ResponseEntity<?> response = controller.signUp("WS-04", new StationController.SignUpRequest("Parque"),
                new MockHttpServletRequest());

        assertThat(response.getStatusCode().value()).isEqualTo(409);
    }

    @Test
    void invalidIdsOrMissingLocationsAreRejectedWithoutCallingCentral() {
        assertThat(controller.signUp("WS 04!", new StationController.SignUpRequest("Parque"),
                new MockHttpServletRequest()).getStatusCode().value()).isEqualTo(400);
        assertThat(controller.signUp("WS-04", new StationController.SignUpRequest(" "),
                new MockHttpServletRequest()).getStatusCode().value()).isEqualTo(400);
        assertThat(central.lastAuthKey).isNull();
    }

    @Test
    void signOffAnswersWithTheResultOfCentral() {
        central.unregistration = UnregistrationResult.WRONG_KEY;
        assertThat(controller.signOff("WS-04", "bad", new MockHttpServletRequest()).getStatusCode().value())
                .isEqualTo(403);

        central.unregistration = UnregistrationResult.UNREGISTERED;
        assertThat(controller.signOff("WS-04", "good", new MockHttpServletRequest()).getStatusCode().value())
                .isEqualTo(204);
    }

    @Test
    void ifCentralIsDownTheStationGetsServiceUnavailable() {
        ResponseEntity<?> response = controller.centralUnavailable(new CentralUnavailableException("down"));

        assertThat(response.getStatusCode().value()).isEqualTo(503);
    }

    private static final class FakeCentral implements CentralRegistrations {

        RegistrationResult registration = RegistrationResult.REGISTERED;
        UnregistrationResult unregistration = UnregistrationResult.UNREGISTERED;
        String lastAuthKey;
        String lastClientIp;

        @Override
        public RegistrationResult register(String stationId, String location, String authKey, String clientIp) {
            lastAuthKey = authKey;
            lastClientIp = clientIp;
            return registration;
        }

        @Override
        public UnregistrationResult unregister(String stationId, String authKey, String clientIp) {
            return unregistration;
        }

        @Override
        public Optional<String> find(String stationId) {
            return Optional.empty();
        }
    }
}
