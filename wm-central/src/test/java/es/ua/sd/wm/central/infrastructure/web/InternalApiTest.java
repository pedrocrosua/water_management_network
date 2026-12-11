package es.ua.sd.wm.central.infrastructure.web;

import es.ua.sd.wm.common.security.MessageCipher;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** Arranca el WM_Central real y prueba su API interna por HTTP, como lo hará WM_Registry. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "internal.token=test-token")
@EmbeddedKafka(bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class InternalApiTest {

    @TempDir
    static Path databaseFolder;

    @DynamicPropertySource
    static void useTemporaryDatabase(DynamicPropertyRegistry properties) {
        properties.add("db.path", () -> databaseFolder.resolve("internal.db").toString());
        properties.add("socket.port", () -> 0);
    }

    @Value("${local.server.port}")
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void withoutTheInternalTokenEveryCallIsRejected() throws Exception {
        assertThat(send(get("/internal/registrations/WS-01").build()).statusCode()).isEqualTo(401);
        assertThat(send(get("/internal/registrations/WS-01").header("X-Internal-Token", "wrong").build())
                .statusCode()).isEqualTo(401);
    }

    @Test
    void registerFindAndUnregisterAStation() throws Exception {
        String authKey = MessageCipher.newKey();
        String body = "{\"location\":\"Parque Lo Morant\",\"authKey\":\"" + authKey + "\"}";

        assertThat(send(put("/internal/registrations/WS-07", body)).statusCode()).isEqualTo(201);
        assertThat(send(put("/internal/registrations/WS-07", body)).statusCode()).isEqualTo(409);

        HttpResponse<String> found = send(withToken(get("/internal/registrations/WS-07")).build());
        assertThat(found.statusCode()).isEqualTo(200);
        assertThat(found.body()).contains("Parque Lo Morant").doesNotContain(authKey);

        assertThat(send(delete("/internal/registrations/WS-07", MessageCipher.newKey())).statusCode()).isEqualTo(403);
        assertThat(send(delete("/internal/registrations/WS-07", authKey)).statusCode()).isEqualTo(204);
        assertThat(send(withToken(get("/internal/registrations/WS-07")).build()).statusCode()).isEqualTo(404);
    }

    private HttpRequest.Builder get(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET();
    }

    private HttpRequest put(String path, String json) {
        return withToken(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)))
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(json))
                .build();
    }

    private HttpRequest delete(String path, String authKey) {
        return withToken(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)))
                .header("X-Auth-Key", authKey)
                .DELETE()
                .build();
    }

    private static HttpRequest.Builder withToken(HttpRequest.Builder request) {
        return request.header("X-Internal-Token", "test-token");
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
