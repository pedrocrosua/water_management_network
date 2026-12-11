package es.ua.sd.wm.front;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** La página sabe dónde está API_Central por /config.js. */
class ConfigControllerTest {

    @Test
    void theScriptGivesThePageTheAddressOfApiCentral() {
        ConfigController config = new ConfigController("https://api-central.up.railway.app/");

        assertThat(config.config()).isEqualTo("window.API_CENTRAL_URL = \"https://api-central.up.railway.app\";\n");
    }

    @Test
    void anAddressThatCouldBreakTheScriptIsRejectedOnStart() {
        assertThatThrownBy(() -> new ConfigController("https://x.com\";alert(1);//"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ConfigController("javascript:alert(1)"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
