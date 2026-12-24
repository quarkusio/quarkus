package io.quarkus.test.junit.classloading;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URL;
import java.net.URLClassLoader;

import org.junit.jupiter.api.Test;

import io.quarkus.test.common.FacadeClassLoaderProvider;

class FacadeClassLoaderTest {

    /**
     * Surefire runs the discovery twice, and the context class loader is not the same each time.
     */
    @Test
    void testClassIsLoadedOnceForSeveralDiscoveries() throws Exception {
        try (FacadeClassLoader facadeLoader = new FacadeClassLoader(getClass().getClassLoader())) {
            ClassLoader first = discover(facadeLoader).getClassLoader();
            assertThat(first).isInstanceOf(ProvidedClassLoader.class);
            assertThat(discover(facadeLoader).getClassLoader()).isSameAs(first);
        }
    }

    private static Class<?> discover(FacadeClassLoader facadeLoader) throws ClassNotFoundException {
        ClassLoader discoveryLoader = new ClassLoader(facadeLoader) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                return facadeLoader.loadClass(name);
            }
        };
        return Class.forName(ProvidedTest.class.getName(), false, discoveryLoader);
    }

    static class ProvidedTest {
    }

    public static class Provider implements FacadeClassLoaderProvider {

        @Override
        public ClassLoader getClassLoader(String name, ClassLoader parent) {
            return name.equals(ProvidedTest.class.getName()) ? new ProvidedClassLoader(parent) : null;
        }
    }

    private static class ProvidedClassLoader extends URLClassLoader {

        ProvidedClassLoader(ClassLoader parent) {
            super(new URL[] { ProvidedTest.class.getProtectionDomain().getCodeSource().getLocation() }, parent);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            return name.equals(ProvidedTest.class.getName()) ? findClass(name) : super.loadClass(name, resolve);
        }
    }
}
