package io.quarkus.devservices.crossclassloader.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class RunningDevServicesRegistryTest {

    @Test
    void publishesToAllTheServicesOfTheLaunchMode() {
        RunningDevServicesRegistry registry = RunningDevServicesRegistry.INSTANCE;
        UUID application = UUID.randomUUID();
        List<String> received = new ArrayList<>();
        register(registry, application, "first", "TEST", received);
        register(registry, application, "second", "TEST", received);
        register(registry, application, "other", "DEVELOPMENT", received);
        try {
            registry.publish("TEST", RunningDevServicesRegistry.HTTP_ADDRESS, "http://localhost:8081");

            assertThat(received).containsExactlyInAnyOrder(
                    "first quarkus.http.address=http://localhost:8081",
                    "second quarkus.http.address=http://localhost:8081");
        } finally {
            registry.closeOwnRunningServices(application, "TEST");
            registry.closeOwnRunningServices(application, "DEVELOPMENT");
        }
    }

    private static void register(RunningDevServicesRegistry registry, UUID application, String name, String launchMode,
            List<String> received) {
        registry.addRunningService(
                new ComparableDevServicesConfig(application, new DevServiceOwner("feature", launchMode, name), null, null),
                new RunningService("feature", name, java.util.Map.of(), null, () -> {
                }, false, (key, value) -> received.add(name + " " + key + "=" + value)));
    }
}
