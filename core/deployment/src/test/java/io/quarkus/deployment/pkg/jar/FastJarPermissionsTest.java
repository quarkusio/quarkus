package io.quarkus.deployment.pkg.jar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIOException;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FastJarPermissionsTest {

    @TempDir
    Path tempDir;

    @BeforeEach
    void assumePosix() {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
    }

    @Test
    void probePropagatesIoFailuresOnPosix() throws IOException {
        Path file = Files.createFile(tempDir.resolve("not-a-directory"));
        assertThatIOException().isThrownBy(() -> AbstractFastJarBuilder.probeNewFilePermissions(file));
    }

    @Test
    void probeReturnsNullWithoutPosixSupport() throws IOException {
        try (var zip = FileSystems.newFileSystem(tempDir.resolve("archive.zip"), Map.of("create", "true"))) {
            assertThat(AbstractFastJarBuilder.probeNewFilePermissions(zip.getPath("/"))).isNull();
        }
    }

    @Test
    void makeReadableDoesNotGrantMoreThanTheUmaskAllows() throws IOException {
        Path file = createFile("rw-------");

        AbstractFastJarBuilder.makeReadable(file, PosixFilePermissions.fromString("rw-r-----"));

        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo("rw-r-----");
    }

    @Test
    void makeReadableKeepsExistingPermissions() throws IOException {
        Path file = createFile("rwxr-x---");

        AbstractFastJarBuilder.makeReadable(file, PosixFilePermissions.fromString("rw-------"));

        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo("rwxr-x---");
    }

    @Test
    void makeReadableFollowsExistingLinksAndSkipsDanglingLinks() throws IOException {
        Path file = createFile("rw-------");
        Path link = Files.createSymbolicLink(tempDir.resolve("link"), file.getFileName());
        var permissions = PosixFilePermissions.fromString("rw-r-----");

        AbstractFastJarBuilder.makeReadable(link, permissions);
        assertThat(Files.getPosixFilePermissions(file)).isEqualTo(permissions);

        Files.delete(file);
        AbstractFastJarBuilder.makeReadable(link, permissions);
        assertThat(Files.readSymbolicLink(link)).isEqualTo(file.getFileName());
        assertThat(file).doesNotExist();
    }

    @ParameterizedTest
    @ValueSource(ints = { 01755, 01730 })
    void makeReadablePreservesStickyBit(int initialMode) throws IOException {
        assumeTrue(tempDir.getFileSystem().supportedFileAttributeViews().contains("unix"));
        Path directory = Files.createDirectory(tempDir.resolve("shared"));
        Files.setAttribute(directory, "unix:mode", initialMode);

        AbstractFastJarBuilder.makeReadable(directory, PosixFilePermissions.fromString("rw-r-----"));

        assertThat((int) Files.getAttribute(directory, "unix:mode") & 07777).isEqualTo(initialMode | 0040);
    }

    @Test
    void makeReadableGrantsReadToEveryoneWithPermissiveUmask() throws IOException {
        Path file = createFile("rw-------");

        AbstractFastJarBuilder.makeReadable(file, PosixFilePermissions.fromString("rw-r--r--"));

        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo("rw-r--r--");
    }

    @Test
    void makeReadableHandlesFileWithoutPermissions() throws IOException {
        Path file = createFile("---------");

        AbstractFastJarBuilder.makeReadable(file, PosixFilePermissions.fromString("rw-r-----"));

        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo("r--r-----");
    }

    private Path createFile(String permissions) throws IOException {
        Path file = Files.createFile(tempDir.resolve("file"));
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(permissions));
        return file;
    }
}
