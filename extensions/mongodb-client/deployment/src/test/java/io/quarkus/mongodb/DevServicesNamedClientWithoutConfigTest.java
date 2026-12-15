package io.quarkus.mongodb;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.logging.LogRecord;

import jakarta.inject.Inject;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.mongodb.client.MongoClient;

import io.quarkus.mongodb.runtime.MongoConfig;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.config.Config;

/**
 * Dev Services must configure a named client without any configuration using the unquoted name.
 */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "Dev Services require Docker, which is not available on Windows CI")
public class DevServicesNamedClientWithoutConfigTest {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withEmptyApplication()
            .setLogRecordPredicate(record -> record.getMessage() != null && record.getMessage().contains("SRCFG01009"))
            .assertLogRecords(records -> assertThat(records)
                    .extracting(LogRecord::getMessage)
                    .isEmpty());

    @Inject
    @MongoClientName("second")
    MongoClient client;

    @Inject
    MongoConfig mongoConfig;

    @Test
    void devServicesConfigureNamedClient() {
        assertThat(mongoConfig.clients().get("second").connectionString()).isPresent();
        assertThat(client.getDatabase("admin").runCommand(new Document("ping", 1)).get("ok")).isEqualTo(1.0);

        // a lookup by the unquoted name finds the connection string set by Dev Services
        assertThat(Config.get().getOptionalValue("quarkus.mongodb.second.connection-string", String.class)).isPresent();
    }
}
