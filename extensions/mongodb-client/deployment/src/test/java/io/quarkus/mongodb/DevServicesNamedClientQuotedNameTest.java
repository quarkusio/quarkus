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

/**
 * Dev Services must configure a named client configured with a quoted name, so the
 * connection string it sets is not discarded by the config mapping, and must use the database configured with the
 * quoted name.
 */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "Dev Services require Docker, which is not available on Windows CI")
public class DevServicesNamedClientQuotedNameTest {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.mongodb.\"second\".database", "named-db")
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
        assertThat(mongoConfig.clients().get("second").connectionString())
                .hasValueSatisfying(connectionString -> assertThat(connectionString).contains("/named-db"));

        assertThat(client.getDatabase("admin").runCommand(new Document("ping", 1)).get("ok")).isEqualTo(1.0);
    }
}
