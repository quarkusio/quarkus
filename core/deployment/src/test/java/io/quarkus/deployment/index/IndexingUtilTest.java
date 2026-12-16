package io.quarkus.deployment.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.jboss.jandex.DotName;
import org.jboss.jandex.Index;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.quarkus.paths.OpenPathTree;
import io.quarkus.paths.PathTree;

class IndexingUtilTest {

    private static final String CLASS_PATH = IndexingUtilTest.class.getName().replace('.', '/') + ".class";

    // the ServiceLoader provider configuration file of a service named "demo.class"
    private static final String SERVICE_FILE = "META-INF/services/demo.class";

    // a plain text file under META-INF/versions/ whose folder is not a Java version
    private static final String DOCS_FILE = "META-INF/versions/docs/demo.class";

    @TempDir
    Path tempDir;

    @Test
    void isClassFile() {
        assertThat(IndexingUtil.isClassFile("org/acme/Foo.class")).isTrue();
        assertThat(IndexingUtil.isClassFile("/org/acme/Foo.class")).isTrue();
        assertThat(IndexingUtil.isClassFile("Foo.class")).isTrue();
        assertThat(IndexingUtil.isClassFile("module-info.class")).isTrue();
        assertThat(IndexingUtil.isClassFile("META-INF/versions/17/org/acme/Foo.class")).isTrue();
        assertThat(IndexingUtil.isClassFile("META-INF/versions/9/org/acme/Foo.class")).isTrue();
        assertThat(IndexingUtil.isClassFile("META-INF/versions/25/module-info.class")).isTrue();

        assertThat(IndexingUtil.isClassFile("org/acme/Foo.java")).isFalse();
        assertThat(IndexingUtil.isClassFile("org/acme/application.properties")).isFalse();
        assertThat(IndexingUtil.isClassFile(SERVICE_FILE)).isFalse();
        assertThat(IndexingUtil.isClassFile("/" + SERVICE_FILE)).isFalse();
        assertThat(IndexingUtil.isClassFile("META-INF/Foo.class")).isFalse();
        assertThat(IndexingUtil.isClassFile("META-INF/versions/17/META-INF/services/demo.class")).isFalse();
        assertThat(IndexingUtil.isClassFile("META-INF/versions/Foo.class")).isFalse();
        // the version segment must be a decimal number of at least 9 with no leading zeroes
        assertThat(IndexingUtil.isClassFile(DOCS_FILE)).isFalse();
        assertThat(IndexingUtil.isClassFile("META-INF/versions//org/acme/Foo.class")).isFalse();
        assertThat(IndexingUtil.isClassFile("META-INF/versions/8/org/acme/Foo.class")).isFalse();
        assertThat(IndexingUtil.isClassFile("META-INF/versions/0/org/acme/Foo.class")).isFalse();
        assertThat(IndexingUtil.isClassFile("META-INF/versions/017/org/acme/Foo.class")).isFalse();
        assertThat(IndexingUtil.isClassFile("META-INF/versions/-17/org/acme/Foo.class")).isFalse();
        assertThat(IndexingUtil.isClassFile("META-INF/versions/17a/org/acme/Foo.class")).isFalse();
    }

    @Test
    void indexTreeSkipsFileUnderInvalidMultiReleaseVersion() throws IOException {
        Path dir = tempDir.resolve("classes");
        writeClass(dir.resolve(CLASS_PATH));
        writeServiceFile(dir.resolve(DOCS_FILE));

        try (OpenPathTree tree = PathTree.ofDirectoryOrArchive(dir).open()) {
            assertIndexed(IndexingUtil.indexTree(tree, null));
        }
    }

    @Test
    void indexTreeSkipsServiceFileEndingWithClass() throws IOException {
        Path dir = tempDir.resolve("classes");
        writeClass(dir.resolve(CLASS_PATH));
        writeServiceFile(dir.resolve(SERVICE_FILE));

        try (OpenPathTree tree = PathTree.ofDirectoryOrArchive(dir).open()) {
            assertIndexed(IndexingUtil.indexTree(tree, null));
        }
    }

    @Test
    void indexJarSkipsServiceFileEndingWithClass() throws IOException {
        Path jar = tempDir.resolve("app.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry(CLASS_PATH));
            out.write(classBytes());
            out.closeEntry();
            out.putNextEntry(new JarEntry(SERVICE_FILE));
            out.write("demo.Impl\n".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }

        assertIndexed(IndexingUtil.indexJar(jar));
        try (OpenPathTree tree = PathTree.ofDirectoryOrArchive(jar).open()) {
            assertIndexed(IndexingUtil.indexTree(tree, null));
        }
    }

    private static void assertIndexed(Index index) {
        assertThat(index.getKnownClasses()).hasSize(1);
        assertThat(index.getClassByName(DotName.createSimple(IndexingUtilTest.class))).isNotNull();
    }

    private static void writeClass(Path target) throws IOException {
        Files.createDirectories(target.getParent());
        Files.write(target, classBytes());
    }

    private static void writeServiceFile(Path target) throws IOException {
        Files.createDirectories(target.getParent());
        try (OutputStream out = Files.newOutputStream(target)) {
            out.write("demo.Impl\n".getBytes(StandardCharsets.UTF_8));
        }
    }

    private static byte[] classBytes() throws IOException {
        try (InputStream in = IndexingUtilTest.class.getClassLoader().getResourceAsStream(CLASS_PATH)) {
            return in.readAllBytes();
        }
    }
}
