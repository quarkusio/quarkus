package io.quarkus.flyway.deployment;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.flywaydb.core.api.callback.Callback;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;

import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.flyway.runtime.FlywayBuildTimeConfig;

/**
 * Logic to locate and process Flyway {@link Callback} classes.
 * This class also helps to keep the {@link FlywayProcessor} class as lean as possible to make it easier to maintain
 */
class FlywayCallbacksLocator {
    private final Collection<String> dataSourceNames;
    private final FlywayBuildTimeConfig flywayBuildConfig;
    private final CombinedIndexBuildItem combinedIndexBuildItem;

    private FlywayCallbacksLocator(Collection<String> dataSourceNames, FlywayBuildTimeConfig flywayBuildConfig,
            CombinedIndexBuildItem combinedIndexBuildItem) {
        this.dataSourceNames = dataSourceNames;
        this.flywayBuildConfig = flywayBuildConfig;
        this.combinedIndexBuildItem = combinedIndexBuildItem;
    }

    public static FlywayCallbacksLocator with(Collection<String> dataSourceNames, FlywayBuildTimeConfig flywayBuildConfig,
            CombinedIndexBuildItem combinedIndexBuildItem) {
        return new FlywayCallbacksLocator(dataSourceNames, flywayBuildConfig, combinedIndexBuildItem);
    }

    /**
     * Main logic to identify callbacks and return them to be processed by the {@link FlywayProcessor}
     *
     * @return Map containing the handles of the callback constructors for each datasource. The datasource name is the
     *         map key
     * @exception ClassNotFoundException if the {@link Callback} class cannot be located by the Quarkus class loader
     */
    public Map<String, List<MethodHandle>> getCallbackConstructors() throws ClassNotFoundException {
        final Map<String, List<MethodHandle>> callbackConstructors = new HashMap<>();
        for (String dataSourceName : dataSourceNames) {
            callbackConstructors.put(dataSourceName, callbackConstructorsForDataSource(dataSourceName));
        }
        return Map.copyOf(callbackConstructors);
    }

    /**
     *
     * Reads the configuration and finds the public no-args constructor of each {@link Callback} class.
     *
     * @return List of the handles of the callback constructors for the datasource
     * @exception ClassNotFoundException if the {@link Callback} class cannot be located by the Quarkus class loader
     */
    private List<MethodHandle> callbackConstructorsForDataSource(String dataSourceName) throws ClassNotFoundException {
        final Optional<List<String>> callbackConfig = flywayBuildConfig.datasources().get(dataSourceName).callbacks();
        if (!callbackConfig.isPresent()) {
            return List.of();
        }
        final Collection<String> callbacks = callbackConfig.get();
        final List<MethodHandle> constructors = new ArrayList<>(callbacks.size());
        for (String callback : callbacks) {
            final ClassInfo clazz = combinedIndexBuildItem.getIndex().getClassByName(DotName.createSimple(callback));
            Objects.requireNonNull(clazz,
                    "Flyway callback not found, please verify the fully qualified name for the class: " + callback);
            if (Modifier.isAbstract(clazz.flags()) || !clazz.hasNoArgsConstructor()) {
                throw new IllegalArgumentException(
                        "Invalid Flyway callback. It shouldn't be abstract and must have a default constructor");
            }
            final Class<? extends Callback> clazzType = Class
                    .forName(callback, false, Thread.currentThread().getContextClassLoader()).asSubclass(Callback.class);
            try {
                constructors.add(MethodHandles.publicLookup().findConstructor(clazzType, MethodType.methodType(void.class)));
            } catch (NoSuchMethodException | IllegalAccessException e) {
                throw new IllegalArgumentException("Invalid Flyway callback " + callback
                        + ". It must be a public class with a public default constructor", e);
            }
        }
        return List.copyOf(constructors);
    }
}
