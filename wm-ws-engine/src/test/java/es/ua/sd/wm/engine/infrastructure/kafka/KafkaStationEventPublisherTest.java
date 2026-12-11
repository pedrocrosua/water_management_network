package es.ua.sd.wm.engine.infrastructure.kafka;

import static org.assertj.core.api.Assertions.assertThat;

import es.ua.sd.wm.common.event.Telemetry;
import es.ua.sd.wm.common.event.Topics;
import es.ua.sd.wm.common.security.MessageCipher;
import es.ua.sd.wm.engine.application.EncryptionKey;
import java.util.Map;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import tools.jackson.databind.json.JsonMapper;

/** Un Kafka real (embebido): lo que publica el Engine viaja cifrado con la clave de la estación. */
@EmbeddedKafka(topics = Topics.STATION_TELEMETRY, partitions = 1)
class KafkaStationEventPublisherTest {

    @Test
    void eventsTravelEncryptedWithTheStationKeyAndAreNotSentWithoutIt(EmbeddedKafkaBroker broker) {
        EncryptionKey key = new EncryptionKey();
        KafkaTemplate<String, String> kafka = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString()),
                new StringSerializer(), new StringSerializer()));
        KafkaStationEventPublisher publisher = new KafkaStationEventPublisher(kafka, JsonMapper.builder().build(), key);

        publisher.publish(new Telemetry("R1", "WS-01", "FO-001", 20.0, 0.3, 1)); // sin clave: no sale
        String stationKey = MessageCipher.newKey();
        key.set(stationKey);
        publisher.publish(new Telemetry("R1", "WS-01", "FO-001", 20.0, 0.7, 2));
        kafka.flush();

        try (Consumer<String, String> consumer = new DefaultKafkaConsumerFactory<>(
                KafkaTestUtils.consumerProps(broker, "test", true), new StringDeserializer(), new StringDeserializer())
                .createConsumer()) {
            broker.consumeFromAnEmbeddedTopic(consumer, Topics.STATION_TELEMETRY);
            ConsumerRecord<String, String> record = KafkaTestUtils.getSingleRecord(consumer, Topics.STATION_TELEMETRY);

            assertThat(record.key()).isEqualTo("WS-01");
            assertThat(record.value()).doesNotContain("TELEMETRY").doesNotContain("FO-001");
            assertThat(MessageCipher.decrypt(record.value(), stationKey))
                    .contains("\"type\":\"TELEMETRY\"").contains("\"elapsedSeconds\":2");
        }
    }
}
