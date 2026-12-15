package io.quarkus.infinispan.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.logging.LogRecord;

import jakarta.inject.Inject;

import org.infinispan.client.hotrod.RemoteCacheManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.infinispan.client.InfinispanClientName;
import io.quarkus.infinispan.client.runtime.InfinispanClientsRuntimeConfig;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Dev Services must configure a named client configured with a quoted name, so the hosts and
 * credentials it sets are not discarded by the config mapping.
 */
public class DevServicesNamedClientQuotedNameTest {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.infinispan-client.devservices.enabled", "false")
            .overrideConfigKey("quarkus.infinispan-client.\"site-lon\".devservices.enabled", "true")
            // BASIC intelligence avoids connection timeouts where container IPs are not routable
            .overrideConfigKey("quarkus.infinispan-client.\"site-lon\".client-intelligence", "BASIC")
            .setLogRecordPredicate(record -> record.getMessage() != null && record.getMessage().contains("SRCFG01009"))
            .assertLogRecords(records -> assertThat(records)
                    .extracting(LogRecord::getMessage)
                    .isEmpty());

    @Inject
    @InfinispanClientName("site-lon")
    RemoteCacheManager cacheManager;

    @Inject
    InfinispanClientsRuntimeConfig infinispanClientsRuntimeConfig;

    @Test
    void devServicesConfigureNamedClient() {
        assertThat(infinispanClientsRuntimeConfig.namedInfinispanClients().get("site-lon").hosts()).isPresent();
        assertThat(cacheManager.getConfiguration().servers()).isNotEmpty();
        // requires a connection to the server started by Dev Services
        assertThat(cacheManager.getCacheNames()).isNotNull();
    }
}
