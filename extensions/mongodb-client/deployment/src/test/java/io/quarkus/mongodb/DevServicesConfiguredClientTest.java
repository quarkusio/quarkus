package io.quarkus.mongodb;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.mongodb.client.MongoClient;

import io.quarkus.mongodb.reactive.ReactiveMongoClient;
import io.quarkus.mongodb.runtime.MongoConfig;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * A client with Dev Services configuration gets a Dev Service even when it is not injected, so that it can be created
 * programmatically. No client bean is registered for it, and it replaces the default client fallback.
 */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "Dev Services require Docker, which is not available on Windows CI")
public class DevServicesConfiguredClientTest {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.mongodb.configured.devservices.properties.appName", "configured-app");

    @Inject
    @Any
    Instance<MongoClient> clients;

    @Inject
    @Any
    Instance<ReactiveMongoClient> reactiveClients;

    @Inject
    MongoConfig mongoConfig;

    @Test
    void devServicesConfigureTheConfiguredClientOnly() {
        assertThat(mongoConfig.clients().get("configured").connectionString())
                .hasValueSatisfying(connectionString -> assertThat(connectionString).contains("appName=configured-app"));
        assertThat(mongoConfig.clients().get(MongoConfig.DEFAULT_CLIENT_NAME).connectionString()).isEmpty();

        assertThat(clients.isUnsatisfied()).isTrue();
        assertThat(reactiveClients.isUnsatisfied()).isTrue();
    }
}
