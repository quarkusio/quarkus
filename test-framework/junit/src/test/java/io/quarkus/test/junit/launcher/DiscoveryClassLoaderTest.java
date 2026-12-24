package io.quarkus.test.junit.launcher;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.classloading.FacadeClassLoader;

class DiscoveryClassLoaderTest {

    @Test
    void discoveredClassesCanBeUnloadedWhileTheFacadeClassLoaderIsReachable() throws Exception {
        assertThat(isUnloadedAfterDiscoveryWith(DiscoveryClassLoader::new)).isTrue();
    }

    /**
     * Documents the JVM behavior which makes the {@link DiscoveryClassLoader} necessary.
     */
    @Test
    void discoveredClassesCannotBeUnloadedWhenLoadedDirectlyWithTheFacadeClassLoader() throws Exception {
        assertThat(isUnloadedAfterDiscoveryWith(facadeLoader -> facadeLoader)).isFalse();
    }

    private static boolean isUnloadedAfterDiscoveryWith(Function<FacadeClassLoader, ClassLoader> discoveryLoader)
            throws Exception {
        ApplicationParentClassLoader parent = new ApplicationParentClassLoader();
        try (FacadeClassLoader facadeLoader = new FacadeClassLoader(parent)) {
            WeakReference<ClassLoader> applicationLoader = discover(parent, discoveryLoader.apply(facadeLoader));
            for (int i = 0; i < 10 && applicationLoader.get() != null; i++) {
                System.gc();
                Thread.sleep(50);
            }
            return applicationLoader.get() == null;
        }
    }

    private static WeakReference<ClassLoader> discover(ApplicationParentClassLoader parent, ClassLoader discoveryLoader)
            throws ClassNotFoundException {
        parent.applicationLoader = new ApplicationClassLoader();
        Class<?> testClass = Class.forName(DiscoveredTest.class.getName(), false, discoveryLoader);
        assertThat(testClass.getClassLoader()).isSameAs(parent.applicationLoader);
        parent.applicationLoader = null;
        return new WeakReference<>(testClass.getClassLoader());
    }

    static class DiscoveredTest {
    }

    private static class ApplicationParentClassLoader extends ClassLoader {

        private ClassLoader applicationLoader;

        ApplicationParentClassLoader() {
            super(DiscoveryClassLoaderTest.class.getClassLoader());
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            return name.equals(DiscoveredTest.class.getName()) ? applicationLoader.loadClass(name)
                    : super.loadClass(name, resolve);
        }
    }

    private static class ApplicationClassLoader extends ClassLoader {

        ApplicationClassLoader() {
            super(DiscoveryClassLoaderTest.class.getClassLoader());
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!name.equals(DiscoveredTest.class.getName())) {
                return super.loadClass(name, resolve);
            }
            try (InputStream in = getResourceAsStream(name.replace('.', '/') + ".class")) {
                byte[] bytes = in.readAllBytes();
                return defineClass(name, bytes, 0, bytes.length);
            } catch (IOException e) {
                throw new ClassNotFoundException(name, e);
            }
        }
    }
}
