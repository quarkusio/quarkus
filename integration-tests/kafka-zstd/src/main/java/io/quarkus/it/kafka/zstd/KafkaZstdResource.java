package io.quarkus.it.kafka.zstd;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.Future;

import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.Metric;
import org.apache.kafka.common.MetricName;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.IntegerDeserializer;
import org.apache.kafka.common.serialization.IntegerSerializer;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.smallrye.common.annotation.Blocking;

@Path("/kafka")
@Blocking
public class KafkaZstdResource {

    @ConfigProperty(name = "kafka.bootstrap.servers")
    String bootstrapServers;

    /**
     * Sends {@code count} records, the value of the record with key {@code i} being {@code Payloads.bytes(size, i)}.
     *
     * @return the compression rate reported by the producer: the size of the compressed batches divided by their
     *         uncompressed size
     */
    @POST
    @Path("/{topic}")
    public double produce(@PathParam("topic") String topic, @QueryParam("count") int count, @QueryParam("size") int size,
            @QueryParam("compression") @DefaultValue("zstd") String compression) throws Exception {
        Properties props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, IntegerSerializer.class.getName());
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class.getName());
        props.put(ProducerConfig.COMPRESSION_TYPE_CONFIG, compression);
        // several records per batch, several batches per request
        props.put(ProducerConfig.BATCH_SIZE_CONFIG, 256 * 1024);
        props.put(ProducerConfig.LINGER_MS_CONFIG, 100);
        try (KafkaProducer<Integer, byte[]> producer = new KafkaProducer<>(props)) {
            List<Future<RecordMetadata>> sent = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                sent.add(producer.send(new ProducerRecord<>(topic, i, Payloads.bytes(size, i))));
            }
            producer.flush();
            for (Future<RecordMetadata> future : sent) {
                future.get();
            }
            for (Map.Entry<MetricName, ? extends Metric> metric : producer.metrics().entrySet()) {
                if (metric.getKey().group().equals("producer-metrics")
                        && metric.getKey().name().equals("compression-rate-avg")) {
                    return (Double) metric.getValue().metricValue();
                }
            }
            throw new IllegalStateException("The producer does not expose its compression rate");
        }
    }

    /**
     * Reads the topic from the beginning, until {@code count} records are received.
     *
     * @return the number of records with the value {@link #produce} sends for their key
     */
    @GET
    @Path("/{topic}")
    public int consume(@PathParam("topic") String topic, @QueryParam("count") int count, @QueryParam("size") int size) {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "app-" + UUID.randomUUID());
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, IntegerDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class.getName());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        int received = 0;
        int valid = 0;
        try (KafkaConsumer<Integer, byte[]> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of(topic));
            long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
            while (received < count && System.nanoTime() < deadline) {
                for (ConsumerRecord<Integer, byte[]> record : consumer.poll(Duration.ofMillis(500))) {
                    received++;
                    if (Arrays.equals(record.value(), Payloads.bytes(size, record.key()))) {
                        valid++;
                    }
                }
            }
        }
        return valid;
    }
}
