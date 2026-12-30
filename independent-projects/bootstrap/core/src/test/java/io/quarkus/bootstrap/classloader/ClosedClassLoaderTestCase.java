package io.quarkus.bootstrap.classloader;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.quarkus.bootstrap.classloading.MemoryClassPathElement;
import io.quarkus.bootstrap.classloading.QuarkusClassLoader;

public class ClosedClassLoaderTestCase {

    private static final String CLASS_NAME = ClassToLoad.class.getName();
    private static final String CLASS_RESOURCE = CLASS_NAME.replace('.', '/') + ".class";

    /**
     * A class loader may stay reachable long after it was closed, for instance because JUnit keeps the test classes until
     * the end of the run. It must not keep the content of the transformed and generated classes with it.
     */
    @Test
    public void closedClassLoaderReleasesInMemoryClasses() throws Exception {
        Map<String, byte[]> transformedClasses = new HashMap<>(Map.of(CLASS_RESOURCE, classBytes()));
        Map<String, byte[]> generatedClasses = new HashMap<>(
                Map.of(CLASS_RESOURCE, classBytes(), "generated.txt", new byte[] { 1 }));
        WeakReference<byte[]> transformed = new WeakReference<>(transformedClasses.get(CLASS_RESOURCE));
        WeakReference<byte[]> generated = new WeakReference<>(generatedClasses.get("generated.txt"));

        QuarkusClassLoader cl = QuarkusClassLoader.builder("test", getClass().getClassLoader(), false)
                .setTransformedClasses(transformedClasses)
                .addNormalPriorityElement(new MemoryClassPathElement(generatedClasses, true))
                .build();
        transformedClasses = null;
        generatedClasses = null;

        Class<?> loaded = cl.loadClass(CLASS_NAME);
        assertSame(cl, loaded.getClassLoader());
        assertNotNull(cl.getResource("generated.txt"));

        cl.close();

        assertCollected(transformed);
        assertCollected(generated);
        assertSame(loaded, cl.loadClass(CLASS_NAME));
    }

    private static byte[] classBytes() throws IOException {
        try (InputStream is = ClosedClassLoaderTestCase.class.getClassLoader().getResourceAsStream(CLASS_RESOURCE)) {
            return is.readAllBytes();
        }
    }

    private static void assertCollected(WeakReference<?> reference) throws InterruptedException {
        for (int i = 0; i < 50 && reference.get() != null; i++) {
            System.gc();
            Thread.sleep(20);
        }
        assertNull(reference.get(), "still reachable from the closed class loader");
    }
}
