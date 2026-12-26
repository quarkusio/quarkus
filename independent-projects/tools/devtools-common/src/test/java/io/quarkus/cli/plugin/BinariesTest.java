package io.quarkus.cli.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import uk.org.webcompere.systemstubs.environment.EnvironmentVariables;
import uk.org.webcompere.systemstubs.jupiter.SystemStub;
import uk.org.webcompere.systemstubs.jupiter.SystemStubsExtension;

@ExtendWith(SystemStubsExtension.class)
class BinariesTest {

    @SystemStub
    EnvironmentVariables environment;

    @Test
    void discoversPluginsAcrossPathEntries(@TempDir Path tempDir) throws IOException {
        Path bin = Files.createDirectory(tempDir.resolve("bin"));
        Path otherBin = Files.createDirectory(tempDir.resolve("other bin"));
        File first = executable(bin, "quarkus-first");
        File second = executable(otherBin, "quarkus-second");
        File unrelated = executable(bin, "other-tool");
        Files.createDirectory(bin.resolve("quarkus-directory"));
        environment.set("PATH", String.join(File.pathSeparator, bin.toString(), tempDir.resolve("missing").toString(),
                otherBin.toString()));

        assertThat(Binaries.findQuarkusPrefixedCommands()).containsExactlyInAnyOrder(first, second);
        assertThat(Binaries.findCommands()).containsExactlyInAnyOrder(first, second, unrelated);
    }

    private static File executable(Path dir, String name) throws IOException {
        File file = Files.createFile(dir.resolve(name)).toFile();
        file.setExecutable(true);
        assumeTrue(file.canExecute(), "Temporary directory must allow execution");
        return file;
    }
}
