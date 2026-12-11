package es.ua.sd.wm.apicentral;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Arranca API_Central de verdad contra un WM_Central falso: un servidor HTTP mínimo que apunta
 * cada petición que recibe y contesta como lo haría WM_Central.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"internal.token=internal-test", "alerts.token=alerts-test"})
class ApiCentralTest {

    /** Una petición tal como le llega a WM_Central. */
    record Received(String method, String path, String internalToken, String clientIp, String body) {
    }

    private static final List<Received> received = new CopyOnWriteArrayList<>();
    private static HttpServer fakeCentral;
    private static volatile boolean centralDown;

    @Value("${local.server.port}")
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();

    /** Spring llama a este método antes de arrancar API_Central: así ya sabe dónde está "WM_Central". */
    @DynamicPropertySource
    static void startFakeCentral(DynamicPropertyRegistry properties) throws IOException {
        fakeCentral = HttpServer.create(new InetSocketAddress(0), 0);
        fakeCentral.createContext("/internal", ApiCentralTest::answerAsCentral);
        fakeCentral.start();
        properties.add("central.url", () -> "http://localhost:" + fakeCentral.getAddress().getPort());
    }

    @AfterAll
    static void stopFakeCentral() {
        fakeCentral.stop(0);
    }

    @BeforeEach
    void reset() {
        received.clear();
        centralDown = false;
    }

    @Test
    void readsAreForwardedToCentralWithTheInternalToken() throws Exception {
        HttpResponse<String> stations = send(get("/api/stations").header("Origin", "https://front.example").build());

        assertThat(stations.statusCode()).isEqualTo(200);
        assertThat(stations.body()).isEqualTo("[{\"id\":\"WS-01\"}]");
        assertThat(stations.headers().firstValue("Access-Control-Allow-Origin")).isPresent();
        assertThat(send(get("/api/events?limit=5").build()).statusCode()).isEqualTo(200);
        assertThat(received).containsExactly(
                new Received("GET", "/internal/stations", "internal-test", null, ""),
                new Received("GET", "/internal/events?limit=5", "internal-test", null, ""));
    }

    @Test
    void readingsAndAlertsNeedTheTokenOfWmWAndAreForwardedWithTheClientIp() throws Exception {
        String alert = "{\"reason\":\"helada en Teruel,ES\"}";
        assertThat(send(put("/api/alerts/WS-01", alert, null)).statusCode()).isEqualTo(401);
        assertThat(send(put("/api/alerts/WS-01", alert, "wrong-token")).statusCode()).isEqualTo(401);
        assertThat(send(delete("/api/alerts/WS-01", null)).statusCode()).isEqualTo(401);
        assertThat(received).isEmpty();

        assertThat(send(put("/api/alerts/WS-01", alert, "alerts-test")).statusCode()).isEqualTo(204);
        assertThat(send(put("/api/alerts/WS-99", alert, "alerts-test")).statusCode()).isEqualTo(404);
        assertThat(send(delete("/api/alerts/WS-01", "alerts-test")).statusCode()).isEqualTo(204);
        assertThat(send(put("/api/weather/WS-01", "{}", "alerts-test")).statusCode()).isEqualTo(204);
        assertThat(send(put("/api/alerts/WS.01", alert, "alerts-test")).statusCode()).isEqualTo(400);

        assertThat(received).containsExactly(
                new Received("PUT", "/internal/alerts/WS-01", "internal-test", "88.1.2.3", alert),
                new Received("PUT", "/internal/alerts/WS-99", "internal-test", "88.1.2.3", alert),
                new Received("DELETE", "/internal/alerts/WS-01", "internal-test", "88.1.2.3", ""),
                new Received("PUT", "/internal/weather/WS-01", "internal-test", "88.1.2.3", "{}"));
    }

    @Test
    void aBrowserCanReadButCannotSendAlerts() throws Exception {
        HttpRequest preflight = HttpRequest.newBuilder(uri("/api/alerts/WS-01"))
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", "https://front.example")
                .header("Access-Control-Request-Method", "PUT")
                .build();

        assertThat(send(preflight).statusCode()).isEqualTo(403);
    }

    @Test
    void whenCentralDoesNotAnswerTheFrontGetsA503() throws Exception {
        centralDown = true;

        HttpResponse<String> response = send(get("/api/stations").build());

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.body()).contains("WM_Central no está disponible");
    }

    /** Lo que haría WM_Central: WS-99 no existe, los GET devuelven una lista y el resto un 204. */
    private static void answerAsCentral(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        received.add(new Received(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                exchange.getRequestHeaders().getFirst("X-Internal-Token"),
                exchange.getRequestHeaders().getFirst("X-Client-Ip"), body));
        if (centralDown) {
            exchange.close(); // cierra sin contestar, como si WM_Central se hubiera caído
            return;
        }
        if (exchange.getRequestURI().getPath().equals("/internal/alerts/WS-99")) {
            reply(exchange, 404, "text/plain", "Unknown station WS-99");
        } else if (exchange.getRequestMethod().equals("GET")) {
            reply(exchange, 200, "application/json", "[{\"id\":\"WS-01\"}]");
        } else {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        }
    }

    private static void reply(HttpExchange exchange, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private HttpRequest.Builder get(String path) {
        return HttpRequest.newBuilder(uri(path)).GET();
    }

    private HttpRequest put(String path, String json, String token) {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .header("X-Real-IP", "88.1.2.3")
                .PUT(HttpRequest.BodyPublishers.ofString(json));
        if (token != null) {
            request.header("X-Alerts-Token", token);
        }
        return request.build();
    }

    private HttpRequest delete(String path, String token) {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri(path))
                .header("X-Real-IP", "88.1.2.3")
                .DELETE();
        if (token != null) {
            request.header("X-Alerts-Token", token);
        }
        return request.build();
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
