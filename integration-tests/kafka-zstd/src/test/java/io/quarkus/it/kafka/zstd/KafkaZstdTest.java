package io.quarkus.it.kafka.zstd;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.Future;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.config.TopicConfig;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.IntegerDeserializer;
import org.apache.kafka.common.serialization.IntegerSerializer;
import org.junit.jupiter.api.Test;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;

/**
 * Zstandard is the only Kafka compression codec relying on zstd-jni, and nothing else produces or consumes compressed
 * batches in the test suite.
 * <p>
 * The broker runs its own version of zstd-jni: it decompresses the batches the application sends to validate them, and
 * compresses the batches of the topics having {@code compression.type=zstd}. These tests therefore also check that the
 * zstd-jni version of Quarkus and the one of the broker understand each other.
 */
@QuarkusTest
@QuarkusTestResource(KafkaTestResource.class)
public class KafkaZstdTest {

    // several batches of several records, each record spanning more than one Zstandard block (128 KiB)
    private static final int COUNT = 40;
    private static final int SIZE = 150_000;

    @Test
    public void applicationProducesAndConsumes() {
        String topic = newTopic(null);

        assertCompressed(appProduces(topic, "zstd"));
        assertThat(appConsumes(topic)).isEqualTo(COUNT);
    }

    @Test
    public void applicationProducesForAnotherConsumer() {
        String topic = newTopic(null);

        assertCompressed(appProduces(topic, "zstd"));
        assertThat(testConsumes(topic)).isEqualTo(COUNT);
    }

    @Test
    public void applicationConsumesFromAnotherProducer() throws Exception {
        String topic = newTopic(null);

        testProduces(topic);
        assertThat(appConsumes(topic)).isEqualTo(COUNT);
    }

    @Test
    public void applicationConsumesBatchesCompressedByTheBroker() {
        String topic = newTopic("zstd");

        // the application sends uncompressed batches, the broker compresses them
        assertThat(appProduces(topic, "none")).isEqualTo(1.0);
        assertThat(appConsumes(topic)).isEqualTo(COUNT);
    }

    @Test
    public void brokerRecompressesBatchesOfTheApplication() {
        String topic = newTopic("gzip");

        // the broker has to decompress the batches of the application to store them with another codec
        assertCompressed(appProduces(topic, "zstd"));
        assertThat(appConsumes(topic)).isEqualTo(COUNT);
    }

    private static void assertCompressed(double compressionRate) {
        // the payloads are highly compressible
        assertThat(compressionRate).isGreaterThan(0.0).isLessThan(0.5);
    }

    private static double appProduces(String topic, String compression) {
        return Double.parseDouble(RestAssured.given()
                .queryParam("count", COUNT).queryParam("size", SIZE).queryParam("compression", compression)
                .post("/kafka/{topic}", topic)
                .then().statusCode(200)
                .extract().asString());
    }

    private static int appConsumes(String topic) {
        return Integer.parseInt(RestAssured.given()
                .queryParam("count", COUNT).queryParam("size", SIZE)
                .get("/kafka/{topic}", topic)
                .then().statusCode(200)
                .extract().asString());
    }

    private static void testProduces(String topic) throws Exception {
        Properties props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KafkaTestResource.getBootstrapServers());
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, IntegerSerializer.class.getName());
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class.getName());
        props.put(ProducerConfig.COMPRESSION_TYPE_CONFIG, "zstd");
        props.put(ProducerConfig.BATCH_SIZE_CONFIG, 256 * 1024);
        props.put(ProducerConfig.LINGER_MS_CONFIG, 100);
        try (KafkaProducer<Integer, byte[]> producer = new KafkaProducer<>(props)) {
            List<Future<RecordMetadata>> sent = new ArrayList<>();
            for (int i = 0; i < COUNT; i++) {
                sent.add(producer.send(new ProducerRecord<>(topic, i, Payloads.bytes(SIZE, i))));
            }
            for (Future<RecordMetadata> future : sent) {
                future.get();
            }
        }
    }

    private static int testConsumes(String topic) {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KafkaTestResource.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID());
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, IntegerDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class.getName());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        Map<Integer, byte[]> received = new HashMap<>();
        try (KafkaConsumer<Integer, byte[]> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of(topic));
            long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
            while (received.size() < COUNT && System.nanoTime() < deadline) {
                for (ConsumerRecord<Integer, byte[]> record : consumer.poll(Duration.ofMillis(500))) {
                    assertThat(record.value()).isEqualTo(Payloads.bytes(SIZE, record.key()));
                    received.put(record.key(), record.value());
                }
            }
        }
        return received.size();
    }

    /**
     * @param compression the codec the broker stores the batches with, {@code null} to keep the one of the producer
     */
    private static String newTopic(String compression) {
        String name = "zstd-" + UUID.randomUUID();
        NewTopic topic = new NewTopic(name, 1, (short) 1);
        if (compression != null) {
            topic.configs(Map.of(TopicConfig.COMPRESSION_TYPE_CONFIG, compression));
        }
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG,
                KafkaTestResource.getBootstrapServers()))) {
            admin.createTopics(List.of(topic)).all().get();
        } catch (Exception e) {
            throw new IllegalStateException("Unable to create the topic " + name, e);
        }
        return name;
    }
}
