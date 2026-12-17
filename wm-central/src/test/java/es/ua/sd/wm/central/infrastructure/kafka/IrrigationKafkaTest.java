package es.ua.sd.wm.central.infrastructure.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import es.ua.sd.wm.central.application.StationRegistry;
import es.ua.sd.wm.central.application.port.out.StationKeyRepository;
import es.ua.sd.wm.common.event.Topics;
import es.ua.sd.wm.common.model.StationState;
import es.ua.sd.wm.common.security.MessageCipher;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * El WM_Central real con un Kafka real (embebido). El test hace de WM_FO (en claro) y de WM_WS_E
 * (cifrado con la clave de cada estación).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EmbeddedKafka(bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class IrrigationKafkaTest {

    private static final int PARTITIONS_PER_TOPIC = 3;

    @TempDir
    static Path databaseFolder;

    @DynamicPropertySource
    static void useTemporaryDatabaseAndAnyFreePort(DynamicPropertyRegistry properties) {
        properties.add("db.path", () -> databaseFolder.resolve("test.db").toString());
        properties.add("socket.port", () -> 0);
    }

    @Autowired
    private EmbeddedKafkaBroker broker;

    @Autowired
    private KafkaListenerEndpointRegistry listeners;

    @Autowired
    private StationRegistry registry;

    @Autowired
    private JdbcClient database;

    @Autowired
    private StationKeyRepository keys;

    // Clave de cada estación del test, para descifrar sus órdenes.
    private static final Map<String, String> keysByStation = new HashMap<>();

    private KafkaProducer<String, String> producer;
    private KafkaConsumer<String, String> consumer;

    @BeforeEach
    void connectToKafka() {
        // Los listeners de Central empiezan por los mensajes más recientes: hay que esperar a que estén listos.
        listeners.getListenerContainers().forEach(container ->
                ContainerTestUtils.waitForAssignment(container, PARTITIONS_PER_TOPIC));

        producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString()),
                new StringSerializer(), new StringSerializer());
        consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString(),
                ConsumerConfig.GROUP_ID_CONFIG, "test",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"),
                new StringDeserializer(), new StringDeserializer());
        consumer.subscribe(List.of(Topics.STATION_COMMANDS, Topics.OPERATOR_NOTIFICATIONS, Topics.IRRIGATION_PROGRESS));
    }

    @AfterEach
    void disconnectFromKafka() {
        producer.close();
        consumer.close();
    }

    @Test
    void irrigationIsAuthorizedAndItsEndIsSavedAndSummarized() {
        connectStation("WS-01", "Parque de Canalejas");

        producer.send(new ProducerRecord<>(Topics.IRRIGATION_REQUESTS, "WS-01", """
                {"requestId":"R1","source":"OPERATOR","operatorId":"FO-001","stationId":"WS-01","limitSeconds":60,
                 "sourceIp":"88.1.2.3"}
                """));
        List<String> received = receiveUntil(message -> message.contains("AUTHORIZATION_REQUESTED"));
        assertThat(received).anyMatch(message -> message.contains("\"type\":\"START\""));

        sendEncrypted(Topics.STATION_TELEMETRY, "WS-01", keysByStation.get("WS-01"), """
                {"type":"COMMAND_ACK","requestId":"R1","stationId":"WS-01","command":"START","accepted":true}
                """);
        receiveUntil(message -> message.contains("\"type\":\"AUTHORIZED\""));
        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.IRRIGATING);

        // La telemetría cifrada del Engine le llega en claro a WM_FO por su topic de progreso.
        sendEncrypted(Topics.STATION_TELEMETRY, "WS-01", keysByStation.get("WS-01"), """
                {"type":"TELEMETRY","requestId":"R1","stationId":"WS-01","operatorId":"FO-001",
                 "flowLitresPerMinute":20.0,"accumulatedLitres":0.3,"elapsedSeconds":1}
                """);
        receiveUntil(message -> message.contains("\"accumulatedLitres\":0.3"));

        sendEncrypted(Topics.STATION_TELEMETRY, "WS-01", keysByStation.get("WS-01"), """
                {"type":"IRRIGATION_ENDED","requestId":"R1","stationId":"WS-01","operatorId":"FO-001",
                 "totalLitres":20.0,"durationSeconds":60,"reason":"TIME_LIMIT"}
                """);
        receiveUntil(message -> message.contains("\"type\":\"IRRIGATION_ENDED\""));
        assertThat(registry.find("WS-01").orElseThrow().state()).isEqualTo(StationState.AVAILABLE);
        assertThat(database.sql("SELECT end_reason FROM irrigations WHERE station_id = 'WS-01'")
                .query(String.class).list()).containsExactly("TIME_LIMIT");
        assertThat(database.sql("SELECT ip FROM audit_log WHERE actor = 'FO-001' AND action = 'IRRIGATION_REQUESTED'")
                .query(String.class).list()).contains("88.1.2.3");
    }

    @Test
    void eventsNotEncryptedWithTheStationKeyAreIgnoredAuditedAndShownUntilOneIsUnderstood() {
        connectStation("WS-03", "Plaza de los Luceros");
        String event = """
                {"type":"IRRIGATION_ENDED","requestId":"R3","stationId":"WS-03","totalLitres":1.0,
                 "durationSeconds":1,"reason":"TIME_LIMIT"}
                """;

        producer.send(new ProducerRecord<>(Topics.STATION_TELEMETRY, "WS-03", event)); // en claro
        sendEncrypted(Topics.STATION_TELEMETRY, "WS-03", MessageCipher.newKey(), event); // con otra clave

        await().atMost(Duration.ofSeconds(15)).until(() -> auditActionsOf("WS-03").stream()
                .filter("DECRYPT_FAILED"::equals).count() == 2);
        await().atMost(Duration.ofSeconds(5)).until(() -> registry.find("WS-03").orElseThrow().unreadableMessages());

        // Con la clave buena se vuelve a entender: el aviso de la tarjeta desaparece.
        sendEncrypted(Topics.STATION_TELEMETRY, "WS-03", keysByStation.get("WS-03"), event);

        await().atMost(Duration.ofSeconds(15)).until(() -> !registry.find("WS-03").orElseThrow().unreadableMessages());
    }

    @Test
    void aStationRequestOnlyCountsIfItIsEncryptedWithTheKeyOfThatStation() {
        connectStation("WS-04", "Mercado Central");

        producer.send(new ProducerRecord<>(Topics.IRRIGATION_REQUESTS, "WS-04", """
                {"requestId":"R4","source":"STATION","stationId":"WS-04","limitSeconds":30}
                """));
        sendEncrypted(Topics.IRRIGATION_REQUESTS, "WS-04", keysByStation.get("WS-04"), """
                {"requestId":"R5","source":"STATION","stationId":"WS-04","limitSeconds":30}
                """);

        List<String> received = receiveUntil(message -> message.contains("\"requestId\":\"R5\"")
                && message.contains("\"type\":\"START\""));
        assertThat(received).noneMatch(message -> message.contains("\"requestId\":\"R4\""));
        assertThat(auditActionsOf("WS-04")).contains("ACCESS_DENIED");
    }

    /** Registra la estación, le da una clave (como al autenticarse) y la conecta. */
    private void connectStation(String stationId, String location) {
        registry.register(stationId, location);
        String key = MessageCipher.newKey();
        keys.save(stationId, key);
        keysByStation.put(stationId, key);
        registry.connect(stationId);
    }

    /** Lo que envía el Engine: el JSON cifrado y el id de la estación como clave de Kafka. */
    private void sendEncrypted(String topic, String stationId, String key, String json) {
        producer.send(new ProducerRecord<>(topic, stationId, MessageCipher.encrypt(json, key)));
    }

    private List<String> auditActionsOf(String actor) {
        return database.sql("SELECT action FROM audit_log WHERE actor = :actor")
                .param("actor", actor).query(String.class).list();
    }

    @Test
    void requestFromAnUnknownOperatorIsDenied() {
        connectStation("WS-02", "Jardines de Abril");

        producer.send(new ProducerRecord<>(Topics.IRRIGATION_REQUESTS, "WS-02", """
                {"requestId":"R2","source":"OPERATOR","operatorId":"FO-404","stationId":"WS-02","limitSeconds":30}
                """));

        receiveUntil(message -> message.contains("\"type\":\"DENIED\"")
                && message.contains("Unknown operator FO-404"));
    }

    /** Lee órdenes (descifradas), notificaciones y progreso hasta que uno coincide; devuelve todo lo leído. */
    private List<String> receiveUntil(Predicate<String> expected) {
        List<String> received = new ArrayList<>();
        await().atMost(Duration.ofSeconds(15)).until(() -> {
            for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(200))) {
                received.add(readable(record));
            }
            return received.stream().anyMatch(expected);
        });
        return received;
    }

    /** Las órdenes viajan cifradas con la clave de su estación; el resto, en claro. */
    private String readable(ConsumerRecord<String, String> record) {
        if (!record.topic().equals(Topics.STATION_COMMANDS)) {
            return record.value();
        }
        assertThat(record.value()).doesNotContain("stationId");
        return MessageCipher.decrypt(record.value(), keysByStation.get(record.key()));
    }
}
