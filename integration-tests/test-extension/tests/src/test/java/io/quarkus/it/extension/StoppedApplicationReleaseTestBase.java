package io.quarkus.it.extension;

import static org.junit.jupiter.api.Assertions.assertNull;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.AbstractJvmQuarkusTestExtension;

/**
 * Each test profile has its own copy of the extension classes, in a class loader JUnit keeps alive for the whole run. A
 * copy that still references its application after it stopped also keeps the augmentation and deployment class loaders.
 * <p>
 * The subclasses share the copies they ran with through the system properties, the only state common to all profiles,
 * and pass in any order.
 */
abstract class StoppedApplicationReleaseTestBase {

    private static final String EXTENSIONS = StoppedApplicationReleaseTestBase.class.getName();

    @Test
    @SuppressWarnings("unchecked")
    void stoppedApplicationsAreReleased() throws Exception {
        List<Class<?>> extensions = (List<Class<?>>) System.getProperties()
                .computeIfAbsent(EXTENSIONS, key -> new ArrayList<Class<?>>());
        for (Class<?> extension : extensions) {
            Field application = extension.getDeclaredField("runningQuarkusApplication");
            application.setAccessible(true);
            assertNull(application.get(null), "Still referenced from " + extension.getClassLoader());
        }
        extensions.add(AbstractJvmQuarkusTestExtension.class);
    }
}
