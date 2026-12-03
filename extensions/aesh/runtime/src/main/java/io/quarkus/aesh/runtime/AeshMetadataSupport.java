package io.quarkus.aesh.runtime;

import java.util.ArrayList;
import java.util.List;

import org.aesh.command.metadata.MetadataProviderRegistry;
import org.aesh.command.metadata.MetadataRegistry;
import org.jboss.logging.Logger;

/**
 * Runtime entry point for pinning build-time discovered {@link MetadataRegistry}
 * instances in {@link MetadataProviderRegistry} so startup skips scanning
 * every JAR on the classpath for {@code META-INF/aesh/registry}.
 */
public final class AeshMetadataSupport {

    private static final Logger LOG = Logger.getLogger(AeshMetadataSupport.class);

    private AeshMetadataSupport() {
    }

    /**
     * Instantiates the build-time discovered metadata registries and registers
     * them via {@link MetadataProviderRegistry#useOnly(MetadataRegistry...)},
     * disabling runtime classpath discovery.
     *
     * @param registryClassNames fully qualified {@link MetadataRegistry} class names discovered at build time
     */
    public static void useOnly(List<String> registryClassNames) {
        ClassLoader cl = Thread.currentThread().getContextClassLoader();
        if (cl == null) {
            cl = AeshMetadataSupport.class.getClassLoader();
        }
        List<MetadataRegistry> registries = new ArrayList<>(registryClassNames.size());
        for (String className : registryClassNames) {
            try {
                Class<?> cls = cl.loadClass(className);
                if (MetadataRegistry.class.isAssignableFrom(cls)) {
                    registries.add((MetadataRegistry) cls.getDeclaredConstructor().newInstance());
                } else {
                    LOG.debugf("Ignoring %s: does not implement MetadataRegistry", className);
                }
            } catch (Exception e) {
                LOG.debugf(e, "Failed to instantiate Aesh MetadataRegistry %s", className);
            }
        }
        MetadataProviderRegistry.useOnly(registries.toArray(new MetadataRegistry[0]));
    }

    /**
     * Clears explicit registry registrations on application shutdown so
     * dev-mode restarts and test runs do not retain references across classloaders.
     */
    public static void reset() {
        MetadataProviderRegistry.reset();
    }
}
