package es.ua.sd.wm.monitor.infrastructure.credentials;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** El fichero de credenciales en una carpeta temporal. */
class FileCredentialStoreTest {

    @TempDir
    Path folder;

    @Test
    void savesLoadsAndDeletesTheAuthKeyInAFileOnlyItsOwnerCanRead() throws IOException {
        Path file = folder.resolve("credentials").resolve("WS-01.properties");
        FileCredentialStore store = new FileCredentialStore(file);
        assertThat(store.loadAuthKey()).isEmpty();

        store.saveAuthKey("c2VjcmV0");

        assertThat(store.loadAuthKey()).contains("c2VjcmV0");
        assertThat(Files.getPosixFilePermissions(file))
                .containsExactlyInAnyOrder(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);

        store.delete();
        assertThat(store.loadAuthKey()).isEmpty();
    }
}
