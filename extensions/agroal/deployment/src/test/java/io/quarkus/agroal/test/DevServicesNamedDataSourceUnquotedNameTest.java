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

/**
 * Dev Services must not set the same property with quoted and unquoted keys for a named datasource configured with
 * an unquoted name.
 */
public class DevServicesNamedDataSourceUnquotedNameTest {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.datasource.users.devservices.enabled", "true")
            .setLogRecordPredicate(record -> record.getMessage() != null && record.getMessage().contains("SRCFG01009"))
            .assertLogRecords(records -> assertThat(records)
                    .extracting(LogRecord::getMessage)
                    .isEmpty());

    @Inject
    @DataSource("users")
    AgroalDataSource dataSource;

    @Test
    void devServicesStartNamedDataSource() throws Exception {
        assertThat(dataSource.getConfiguration().connectionPoolConfiguration().connectionFactoryConfiguration().jdbcUrl())
                .startsWith("jdbc:h2:")
                .contains("/mem:users;");

        try (Connection connection = dataSource.getConnection()) {
            assertThat(connection.isValid(5)).isTrue();
        }

        // Dev Services only sets the quoted name
        Config config = Config.get();
        assertThat(config.getOptionalValue("quarkus.datasource.\"users\".jdbc.url", String.class)).isPresent();
        assertThat(config.getOptionalValue("quarkus.datasource.users.jdbc.url", String.class)).isEmpty();
    }
}
