package io.quarkus.redis.deployment.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.logging.LogRecord;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.redis.client.RedisClientName;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.runtime.client.config.RedisConfig;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Dev Services must configure a named client configured with a quoted name, so the hosts it
 * sets are not discarded by the config mapping.
 */
public class DevServicesNamedClientQuotedNameTest {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.\"second\".devservices.enabled", "true")
            .overrideConfigKey("quarkus.redis.\"second\".max-pool-size", "7")
            .setLogRecordPredicate(record -> record.getMessage() != null && record.getMessage().contains("SRCFG01009"))
            .assertLogRecords(records -> assertThat(records)
                    .extracting(LogRecord::getMessage)
                    .isEmpty());

    @Inject
    @RedisClientName("second")
    RedisDataSource dataSource;

    @Inject
    RedisConfig redisConfig;

    @Test
    void devServicesConfigureNamedClient() {
        assertThat(redisConfig.clients().get("second").hosts()).isPresent();
        assertThat(redisConfig.clients().get("second").maxPoolSize()).isEqualTo(7);

        dataSource.value(String.class).set("key", "value");
        assertThat(dataSource.value(String.class).get("key")).isEqualTo("value");
    }
}
