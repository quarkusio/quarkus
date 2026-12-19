package io.quarkus.redis.lettuce.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.logging.Level;
import java.util.logging.LogRecord;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.jboss.logmanager.ExtLogRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.redis.client.RedisClientName;
import io.quarkus.redis.client.RedisOptionsCustomizer;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.lettuce.runtime.internal.LettuceClientSetup;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.QuarkusTestResource;
import io.vertx.redis.client.Redis;
import io.vertx.redis.client.RedisOptions;

/**
 * Verifies that a {@link RedisOptionsCustomizer} bean, which the Lettuce backend cannot apply, is reported at startup
 * for a client that only has Lettuce data sources, and not for a client that also has a Vert.x client, to which the
 * customizer is applied.
 */
@QuarkusTestResource(RedisTestResource.class)
public class LettuceVertxCustomizerWarningTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(VertxCustomizer.class))
            .overrideConfigKey("quarkus.redis.hosts", "${quarkus.redis.tr}")
            .overrideConfigKey("quarkus.redis.low-level.hosts", "${quarkus.redis.tr}")
            .setLogRecordPredicate(record -> LettuceClientSetup.class.getName().equals(record.getLoggerName())
                    && record.getLevel().intValue() >= Level.WARNING.intValue())
            .assertLogRecords(records -> assertThat(records)
                    .extracting(LettuceVertxCustomizerWarningTest::message)
                    .singleElement().asString()
                    .contains("Lettuce Redis client '<default>'")
                    .contains("RedisOptionsCustomizer bean(s) " + VertxCustomizer.class.getName())
                    .contains("are not applied by the Lettuce backend")
                    .contains("Implement io.quarkus.redis.lettuce.LettuceClientCustomizer"));

    @Inject
    RedisDataSource ds;

    @Inject
    @RedisClientName("low-level")
    RedisDataSource lowLevelDs;

    @Inject
    @RedisClientName("low-level")
    Redis lowLevel;

    @Test
    void theDataSourcesWork() {
        assertThat(ds.execute("PING").toString()).isEqualTo("PONG");
        assertThat(lowLevelDs.execute("PING").toString()).isEqualTo("PONG");
    }

    private static String message(LogRecord record) {
        return record instanceof ExtLogRecord ext ? ext.getFormattedMessage() : record.getMessage();
    }

    @ApplicationScoped
    public static class VertxCustomizer implements RedisOptionsCustomizer {

        @Override
        public void customize(String clientName, RedisOptions options) {
        }
    }
}
