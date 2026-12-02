package io.quarkus.observability.devresource;

import java.util.Map;
import java.util.Set;

import org.eclipse.microprofile.config.spi.ConfigSource;

public class DevResourcesConfigSource implements ConfigSource {
    @Override
    public Set<String> getPropertyNames() {
        Map<String, String> map = DevResources.ensureStarted();
        return map != null ? map.keySet() : Set.of();
    }

    @Override
    public String getValue(String propertyName) {
        Map<String, String> map = DevResources.ensureStarted();
        return map != null ? map.get(propertyName) : null;
    }

    @Override
    public String getName() {
        return "DevResourcesConfigSource";
    }

    @Override
    public int getOrdinal() {
        // greater than any default Microprofile ConfigSource
        return 500;
    }
}
