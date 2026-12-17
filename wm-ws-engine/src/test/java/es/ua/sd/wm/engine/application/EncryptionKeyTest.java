package es.ua.sd.wm.engine.application;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Test unitario de la clave del Engine y de la opción que simula una clave errónea. */
class EncryptionKeyTest {

    private final EncryptionKey key = new EncryptionKey();

    @Test
    void aWrongKeyCanBeSimulatedAndTheRightOneRestored() {
        key.set("right-key");

        assertThat(key.simulateWrongKey()).isTrue();
        assertThat(key.current()).isNotNull().isNotEqualTo("right-key");

        // Elegir la opción dos veces no hace perder la clave buena.
        assertThat(key.simulateWrongKey()).isTrue();
        assertThat(key.restoreRightKey()).isTrue();
        assertThat(key.current()).isEqualTo("right-key");

        assertThat(key.restoreRightKey()).isFalse(); // ya no se simulaba
    }

    @Test
    void withoutAKeyThereIsNothingToSimulate() {
        assertThat(key.simulateWrongKey()).isFalse();
        assertThat(key.current()).isNull();
    }

    @Test
    void aNewKeyFromTheMonitorEndsTheSimulation() {
        key.set("right-key");
        key.simulateWrongKey();

        key.set("new-key"); // la estación se ha vuelto a autenticar

        assertThat(key.current()).isEqualTo("new-key");
        assertThat(key.restoreRightKey()).isFalse();
    }

    @Test
    void forgettingTheKeyEndsTheSimulation() {
        key.set("right-key");
        key.simulateWrongKey();

        key.forget(); // WM_Central la ha revocado

        assertThat(key.current()).isNull();
        assertThat(key.restoreRightKey()).isFalse();
    }
}
