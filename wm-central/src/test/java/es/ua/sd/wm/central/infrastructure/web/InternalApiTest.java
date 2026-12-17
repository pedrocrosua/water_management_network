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

/** Arranca el WM_Central real y prueba su API interna por HTTP, como lo harán WM_Registry y API_Central. */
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

    @Test
    void weatherAlertsReadingsAndStatusForApiCentral() throws Exception {
        String authKey = MessageCipher.newKey();
        String registration = "{\"location\":\"Parque El Palmeral\",\"authKey\":\"" + authKey + "\"}";
        assertThat(send(put("/internal/registrations/WS-08", registration)).statusCode()).isEqualTo(201);

        assertThat(send(put("/internal/alerts/WS-08", "{\"reason\":\"helada en Teruel,ES\"}")).statusCode())
                .isEqualTo(204);
        assertThat(send(put("/internal/alerts/WS-99", "{\"reason\":\"lluvia\"}")).statusCode()).isEqualTo(404);
        String reading = "{\"stationId\":\"WS-08\",\"city\":\"Teruel,ES\",\"temperature\":-3.5,"
                + "\"condition\":\"Clear\",\"alert\":true,\"message\":\"-3.5 ºC\",\"readAt\":\"2026-12-11T10:00:00Z\"}";
        assertThat(send(put("/internal/weather/WS-08", reading)).statusCode()).isEqualTo(204);
        assertThat(send(put("/internal/weather/WS-01", reading)).statusCode()).isEqualTo(400);

        HttpResponse<String> stations = send(withToken(get("/internal/stations")).build());
        assertThat(stations.statusCode()).isEqualTo(200);
        assertThat(stations.body()).contains("\"id\":\"WS-08\"", "\"registered\":true", "\"weatherAlert\":true")
                .doesNotContain(authKey);
        assertThat(send(withToken(get("/internal/weather")).build()).body()).contains("Teruel,ES");
        assertThat(send(withToken(get("/internal/events")).build()).body()).contains("WEATHER_ALERT");
        assertThat(send(withToken(get("/internal/operators")).build()).statusCode()).isEqualTo(200);
        assertThat(send(withToken(get("/internal/irrigations")).build()).body()).isEqualTo("[]");

        HttpRequest cancel = withToken(HttpRequest.newBuilder(URI.create("http://localhost:" + port
                + "/internal/alerts/WS-08"))).DELETE().build();
        assertThat(send(cancel).statusCode()).isEqualTo(204);
        assertThat(send(withToken(get("/internal/stations")).build()).body()).contains("\"weatherAlert\":false");
        assertThat(send(get("/internal/stations").build()).statusCode()).isEqualTo(401);

        // WM_W no ha podido leer el tiempo: WM_Central lo deja en la auditoría.
        String failed = "{\"stationId\":\"WS-08\",\"city\":\"Teruel,ES\",\"temperature\":null,\"condition\":null,"
                + "\"alert\":false,\"message\":\"OpenWeather no responde\",\"readAt\":\"2026-12-11T10:00:04Z\"}";
        assertThat(send(put("/internal/weather/WS-08", failed)).statusCode()).isEqualTo(204);
        assertThat(send(withToken(get("/internal/events")).build()).body())
                .contains("\"action\":\"ERROR\"", "Imposible acceder al clima de WS-08");
    }

    @Test
    void thePanelSeesTheLatestEventsWithoutTheInternalToken() throws Exception {
        String registration = "{\"location\":\"Parque de la Ereta\",\"authKey\":\"" + MessageCipher.newKey() + "\"}";
        assertThat(send(put("/internal/registrations/WS-09", registration)).statusCode()).isEqualTo(201);

        HttpResponse<String> events = send(get("/api/events").build());
        assertThat(events.statusCode()).isEqualTo(200);
        assertThat(events.body()).contains("\"action\":\"REGISTERED\"", "WS-09");

        // Con limit=1, solo el más reciente.
        String newest = send(get("/api/events?limit=1").build()).body();
        assertThat(newest.split("\"action\"")).hasSize(2);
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
