package io.quarkus.test.junit.launcher;

import io.quarkus.test.junit.classloading.FacadeClassLoader;

/**
 * A disposable view of the {@link FacadeClassLoader}, set as the thread context class loader during test discovery.
 * <p>
 * JUnit loads the test classes with {@link Class#forName(String, boolean, ClassLoader)}. For each class loader that defines
 * such a class, the JVM adds a reference from the class loader passed to that method, and never removes it. These references
 * must not start from the {@link FacadeClassLoader}, which lives as long as the test plan: it would prevent unloading the
 * classes of the applications which have been stopped.
 */
final class DiscoveryClassLoader extends ClassLoader {

    private final FacadeClassLoader facadeLoader;

    DiscoveryClassLoader(FacadeClassLoader facadeLoader) {
        super("DiscoveryLoader", facadeLoader);
        this.facadeLoader = facadeLoader;
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        return facadeLoader.loadClass(name);
    }
}
