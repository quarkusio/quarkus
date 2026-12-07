package io.quarkus.kafka.client.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.logging.Level;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * Verifies that the log cleanup filter lowers the Kafka message about the unused
 * {@code wildfly.sasl.relax-compliance} property to DEBUG. No Kafka broker is needed.
 */
class UnusedConfigLogFilterTest {

    private static final String RELAX_COMPLIANCE = "wildfly.sasl.relax-compliance";

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.devservices.enabled", "false")
            // AbstractConfig logs the message at INFO
            .overrideConfigKey("quarkus.log.category.\"org.apache.kafka.common.config\".level", "INFO")
            .setLogRecordPredicate(record -> record.getMessage() != null
                    && record.getMessage().startsWith("These configurations '[" + RELAX_COMPLIANCE + "]'"))
            // The filter lowers the record below INFO, and the handlers then drop it, as DEBUG is not enabled
            .assertLogRecords(records -> assertThat(records)
                    .noneMatch(record -> record.getLevel().intValue() >= Level.INFO.intValue()));

    @Test
    void unusedConfigMessageIsLowered() {
        ProducerConfig producerConfig = new ProducerConfig(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:9092",
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                RELAX_COMPLIANCE, "true"));
        producerConfig.ignore(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG);
        producerConfig.ignore(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG);
        producerConfig.ignore(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG);
        producerConfig.logUnused();
    }
}
