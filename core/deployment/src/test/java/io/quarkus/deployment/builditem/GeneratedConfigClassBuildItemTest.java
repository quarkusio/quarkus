package io.quarkus.deployment.builditem;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.quarkus.bootstrap.classloading.MemoryClassPathElement;
import io.quarkus.bootstrap.classloading.QuarkusClassLoader;
import io.quarkus.deployment.builditem.GeneratedConfigClassBuildItem.ConfigClassImplementation;
import io.smallrye.config.ConfigMapping;

class GeneratedConfigClassBuildItemTest {
    /**
     * The implementation of a mapping type is looked up in the class loader of that type, so the types that an
     * application mapping gets from a dependency must not have their implementations generated as application classes.
     */
    @Test
    void applicationMappingExtendsDependencyMapping() throws Exception {
        String applicationMapping = ApplicationMapping.class.getName();
        String resource = applicationMapping.replace('.', '/') + ".class";
        byte[] bytes;
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(resource)) {
            bytes = stream.readAllBytes();
        }

        ClassLoader original = Thread.currentThread().getContextClassLoader();
        // Only the mapping root is an application class, the types it extends come from the parent class loader
        try (QuarkusClassLoader classLoader = QuarkusClassLoader.builder("Application", original, false)
                .addNormalPriorityElement(new MemoryClassPathElement(Map.of(resource, bytes), true))
                .build()) {
            Thread.currentThread().setContextClassLoader(classLoader);
            Class<?> root = classLoader.loadClass(applicationMapping);
            assertThat(root.getClassLoader()).isSameAs(classLoader);

            Map<Class<?>, ConfigClassImplementation> elements = GeneratedConfigClassBuildItem.of(root).getElements();
            assertThat(elements).containsOnlyKeys(root, DependencyMapping.class, DependencyMapping.Endpoint.class);
            assertThat(elements.get(root).isApplicationClass()).isTrue();
            assertThat(elements.get(DependencyMapping.class).isApplicationClass()).isFalse();
            assertThat(elements.get(DependencyMapping.Endpoint.class).isApplicationClass()).isFalse();
        } finally {
            Thread.currentThread().setContextClassLoader(original);
        }
    }

    public interface DependencyMapping {
        Map<String, Endpoint> endpoints();

        interface Endpoint {
            String url();
        }
    }

    @ConfigMapping(prefix = "application")
    public interface ApplicationMapping extends DependencyMapping {
    }
}
