package io.quarkus.agroal.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.util.logging.LogRecord;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.agroal.api.AgroalDataSource;
import io.quarkus.agroal.DataSource;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.config.Config;
import io.smallrye.config.SecretKeys;

/**
 * Dev Services must not set the credentials with the quoted name for a named datasource when the user configured them
 * with the unquoted name.
 */
public class DevServicesNamedDataSourceUnquotedCredentialsTest {
    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.datasource.users.devservices.enabled", "true")
            .overrideConfigKey("quarkus.datasource.users.username", "custom")
            .overrideConfigKey("quarkus.datasource.users.password", "secret")
            .setLogRecordPredicate(record -> record.getMessage() != null && record.getMessage().contains("SRCFG01009"))
            .assertLogRecords(records -> assertThat(records)
                    .extracting(LogRecord::getMessage)
                    .isEmpty());

    @Inject
    @DataSource("users")
    AgroalDataSource dataSource;

    @Test
    void devServicesUseUnquotedCredentials() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            assertThat(connection.isValid(5)).isTrue();
            assertThat(connection.getMetaData().getUserName()).isEqualToIgnoringCase("custom");
        }

        // Dev Services do not set the credentials again with the quoted name
        Config config = Config.get();
        assertThat(config.getOptionalValue("quarkus.datasource.\"users\".username", String.class)).isEmpty();
        assertThat(SecretKeys.doUnlocked(
                () -> config.getOptionalValue("quarkus.datasource.\"users\".password", String.class))).isEmpty();
    }
}
