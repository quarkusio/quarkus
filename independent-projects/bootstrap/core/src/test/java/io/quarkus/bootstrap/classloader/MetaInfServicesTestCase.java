package io.quarkus.bootstrap.classloader;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.Collections;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.exporter.ZipExporter;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.quarkus.bootstrap.classloading.ClassPathElement;
import io.quarkus.bootstrap.classloading.QuarkusClassLoader;

public class MetaInfServicesTestCase {

    /**
     * A resource in a subdirectory of {@code META-INF/services/} is not a service file, even if its path matches a class
     * file.
     *
     * @see <a href="https://github.com/quarkusio/quarkus/issues/59090"/>
     */
    @Test
    public void testResourceInServicesSubdirectoryMatchingClassFile(@TempDir Path tempDir) throws Exception {
        String resource = "META-INF/services/" + ClassToLoad.class.getName().replace('.', '/');
        Path jar = tempDir.resolve("test.jar");
        ShrinkWrap.create(JavaArchive.class)
                .addClass(ClassToLoad.class)
                .add(new StringAsset("a"), resource)
                .as(ZipExporter.class).exportTo(jar.toFile());

        try (QuarkusClassLoader cl = QuarkusClassLoader.builder("test", getClass().getClassLoader(), false)
                .addNormalPriorityElement(ClassPathElement.fromPath(jar, true))
                .build()) {
            assertEquals(1, Collections.list(cl.getResources(resource)).size());
        }
    }

    /**
     * A service file is not loaded from the parent if the service class is defined by this class loader.
     *
     * @see <a href="https://github.com/quarkusio/quarkus/issues/7996"/>
     */
    @Test
    public void testServiceFileNotLoadedFromParentForLocalServiceClass(@TempDir Path tempDir) throws Exception {
        String serviceFile = "META-INF/services/" + ClassToLoad.class.getName();
        Path parentJar = tempDir.resolve("parent.jar");
        ShrinkWrap.create(JavaArchive.class)
                .add(new StringAsset("a"), serviceFile)
                .as(ZipExporter.class).exportTo(parentJar.toFile());
        Path childJar = tempDir.resolve("child.jar");
        ShrinkWrap.create(JavaArchive.class)
                .addClass(ClassToLoad.class)
                .as(ZipExporter.class).exportTo(childJar.toFile());

        try (QuarkusClassLoader parent = QuarkusClassLoader.builder("parent", getClass().getClassLoader(), false)
                .addNormalPriorityElement(ClassPathElement.fromPath(parentJar, true))
                .build();
                QuarkusClassLoader child = QuarkusClassLoader.builder("child", parent, false)
                        .addNormalPriorityElement(ClassPathElement.fromPath(childJar, true))
                        .build()) {
            assertEquals(1, Collections.list(parent.getResources(serviceFile)).size());
            assertEquals(0, Collections.list(child.getResources(serviceFile)).size());
        }
    }
}
