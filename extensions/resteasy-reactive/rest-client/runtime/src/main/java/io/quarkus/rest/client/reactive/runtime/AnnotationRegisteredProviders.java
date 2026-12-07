package io.quarkus.rest.client.reactive.runtime;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public abstract class AnnotationRegisteredProviders {
    private final Map<String, Map<Class<?>, Integer>> providers = new HashMap<>();
    private final Map<Class<?>, Integer> globalProviders = new LinkedHashMap<>();

    /**
     * @return the providers of the client interface, each with the priority to register it with, or {@code null} for a
     *         {@code ResponseExceptionMapper} registered without a priority, which is then ordered by its
     *         {@code getPriority()}
     */
    public Map<Class<?>, Integer> getProviders(Class<?> clientClass) {
        return providers.getOrDefault(clientClass.getName(), globalProviders);
    }

    // used by generated code
    // MUST be called after addGlobalProvider
    public void addProviders(String className, Map<Class<?>, Integer> providersForClass) {
        Map<Class<?>, Integer> providers = new LinkedHashMap<>(providersForClass);
        for (Map.Entry<Class<?>, Integer> globalProvider : globalProviders.entrySet()) {
            // a global provider must not replace the priority the client interface registers the same class with
            if (!providers.containsKey(globalProvider.getKey())) {
                providers.put(globalProvider.getKey(), globalProvider.getValue());
            }
        }
        this.providers.put(className, providers);
    }

    // used by generated code
    public void addGlobalProvider(Class<?> providerClass, Integer priority) {
        globalProviders.put(providerClass, priority);
    }
}
