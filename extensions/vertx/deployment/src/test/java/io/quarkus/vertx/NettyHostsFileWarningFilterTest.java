package io.quarkus.vertx;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.logging.Level;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.netty.resolver.HostsFileEntriesProvider;
import io.netty.util.internal.logging.InternalLoggerFactory;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Verifies that the log cleanup filter lowers the Netty hosts file warning to DEBUG.
 * Netty logs this warning with the logger of {@link HostsFileEntriesProvider.Parser}.
 */
class NettyHostsFileWarningFilterTest {

    private static final String HOSTS_FILE_WARNING = "Failed to load and parse hosts file at /etc/hosts";

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withEmptyApplication()
            .setLogRecordPredicate(record -> record.getMessage() != null
                    && record.getMessage().startsWith(HOSTS_FILE_WARNING))
            .assertLogRecords(records -> assertThat(records)
                    .hasSize(1)
                    .allSatisfy(record -> {
                        assertThat(record.getLoggerName()).isEqualTo(HostsFileEntriesProvider.Parser.class.getName());
                        assertThat(record.getLevel().intValue()).isLessThan(Level.INFO.intValue());
                    }));

    @Test
    void hostsFileWarningIsLowered() {
        InternalLoggerFactory.getInstance(HostsFileEntriesProvider.Parser.class)
                .warn(HOSTS_FILE_WARNING, new IOException("test"));
    }
}
