package es.ua.sd.wm.weather.infrastructure.apicentral;

import static org.assertj.core.api.Assertions.assertThat;

import es.ua.sd.wm.weather.application.port.out.ApiCentralException;
import org.junit.jupiter.api.Test;

/** Qué significa cada respuesta de error de API_Central. */
class HttpApiCentralTest {

    @Test
    void aStationUnknownToCentralIsAProblemOfThatStation() {
        ApiCentralException error = HttpApiCentral.errorFor(404, "Unknown station WS-09");

        assertThat(error.getMessage()).isEqualTo("WM_Central does not know this station");
        assertThat(error.unavailable()).isFalse();
    }

    @Test
    void aNotFoundThatDoesNotComeFromCentralMeansApiCentralIsNotRunning() {
        // Railway responde así cuando el servicio no tiene ningún despliegue en marcha.
        ApiCentralException error = HttpApiCentral.errorFor(404,
                "{\"status\":\"error\",\"code\":404,\"message\":\"Application not found\"}");

        assertThat(error.getMessage()).startsWith("API_Central does not answer");
        assertThat(error.unavailable()).isTrue();
    }

    @Test
    void theOtherAnswersKeepTheirMeaning() {
        assertThat(HttpApiCentral.errorFor(401, "").unavailable()).isFalse();
        assertThat(HttpApiCentral.errorFor(401, "").getMessage()).contains("token");
        assertThat(HttpApiCentral.errorFor(503, "").getMessage()).isEqualTo("WM_Central is not available");
        assertThat(HttpApiCentral.errorFor(503, "").unavailable()).isTrue();
        assertThat(HttpApiCentral.errorFor(502, "").unavailable()).isTrue();
        assertThat(HttpApiCentral.errorFor(400, "").unavailable()).isFalse();
    }
}
