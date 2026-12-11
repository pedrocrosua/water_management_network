package es.ua.sd.wm.monitor.infrastructure.credentials;

import es.ua.sd.wm.monitor.application.port.out.CredentialStore;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Optional;
import java.util.Properties;

/**
 * Guarda la authKey en un fichero de propiedades, para no tener que darse de alta otra vez al
 * reiniciar (en Docker, dentro de un volumen). Solo lo puede leer su dueño (permisos 600).
 */
public class FileCredentialStore implements CredentialStore {

    private static final String AUTH_KEY = "authKey";

    private final Path file;

    public FileCredentialStore(Path file) {
        this.file = file;
    }

    @Override
    public Optional<String> loadAuthKey() {
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file)) {
            properties.load(reader);
        } catch (IOException failed) {
            throw new UncheckedIOException("Cannot read " + file, failed);
        }
        String authKey = properties.getProperty(AUTH_KEY, "").trim();
        return authKey.isEmpty() ? Optional.empty() : Optional.of(authKey);
    }

    @Override
    public void saveAuthKey(String authKey) {
        Properties properties = new Properties();
        properties.setProperty(AUTH_KEY, authKey);
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            try (Writer writer = Files.newBufferedWriter(file)) {
                properties.store(writer, "Credenciales de la estacion en WM_Registry. No compartir.");
            }
            onlyTheOwnerCanReadIt();
        } catch (IOException failed) {
            throw new UncheckedIOException("Cannot write " + file, failed);
        }
    }

    @Override
    public void delete() {
        try {
            Files.deleteIfExists(file);
        } catch (IOException failed) {
            throw new UncheckedIOException("Cannot delete " + file, failed);
        }
    }

    /** rw-------: en Linux, solo el dueño del fichero puede leer la authKey. */
    private void onlyTheOwnerCanReadIt() throws IOException {
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException notLinux) {
            // En Windows no hay permisos POSIX: se queda como está.
        }
    }
}
