package io.quarkus.mongodb;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.mongodb.runtime.MongoConfig;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Dev Services must not start a container for a client that is deactivated.
 */
public class DevServicesInactiveClientTest {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.mongodb.active", "false");

    @Inject
    MongoConfig mongoConfig;

    @Test
    void inactiveClientIsNotConfiguredByDevServices() {
        assertThat(mongoConfig.clients().get(MongoConfig.DEFAULT_CLIENT_NAME).connectionString()).isEmpty();
    }
}
