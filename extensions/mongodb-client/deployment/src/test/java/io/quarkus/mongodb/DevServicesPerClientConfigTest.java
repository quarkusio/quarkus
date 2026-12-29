package io.quarkus.mongodb;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.mongodb.client.MongoClient;

import io.quarkus.mongodb.runtime.MongoConfig;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Each client has its own Dev Services configuration.
 */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "Dev Services require Docker, which is not available on Windows CI")
public class DevServicesPerClientConfigTest {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.mongodb.devservices.properties.appName", "default-app")
            .overrideConfigKey("quarkus.mongodb.second.devservices.properties.appName", "second-app")
            .overrideConfigKey("quarkus.mongodb.disabled.devservices.enabled", "false");

    @Inject
    MongoClient defaultClient;

    @Inject
    @MongoClientName("second")
    MongoClient second;

    @Inject
    MongoConfig mongoConfig;

    @Test
    void devServicesUseTheConfigurationOfEachClient() {
        assertThat(mongoConfig.clients().get(MongoConfig.DEFAULT_CLIENT_NAME).connectionString())
                .hasValueSatisfying(connectionString -> assertThat(connectionString).contains("appName=default-app"));
        assertThat(mongoConfig.clients().get("second").connectionString())
                .hasValueSatisfying(connectionString -> assertThat(connectionString).contains("appName=second-app"));
        assertThat(mongoConfig.clients().get("disabled").connectionString()).isEmpty();
    }
}
