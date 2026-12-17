package io.quarkus.jacoco.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.jacoco.core.data.ExecutionDataWriter;
import org.jacoco.core.data.SessionInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;

class ReportCreatorTest {

    @TempDir
    Path tempDir;

    @Test
    void defaultFormats() throws Exception {
        Path reportDir = runReport(Map.of());

        assertThat(reportDir.resolve("jacoco.xml")).isNotEmptyFile();
        assertThat(reportDir.resolve("jacoco.csv")).isNotEmptyFile();
        assertThat(reportDir.resolve("index.html")).isNotEmptyFile();
        assertThat(reportDir.resolve("error.txt")).doesNotExist();
    }

    @Test
    void xmlOnlyFormat() throws Exception {
        Path reportDir = runReport(Map.of("quarkus.jacoco.formats", "XML"));

        assertThat(reportDir.toFile().list()).containsExactly("jacoco.xml");
        assertThat(reportDir.resolve("jacoco.xml")).isNotEmptyFile();
    }

    @Test
    void selectedFormats() throws Exception {
        Path reportDir = runReport(Map.of("quarkus.jacoco.formats", "html,csv"));

        assertThat(reportDir.resolve("index.html")).isNotEmptyFile();
        assertThat(reportDir.resolve("jacoco.csv")).isNotEmptyFile();
        assertThat(reportDir.resolve("jacoco.xml")).doesNotExist();
        assertThat(reportDir.resolve("error.txt")).doesNotExist();
    }

    private Path runReport(Map<String, String> overrides) throws Exception {
        JacocoConfig config = buildConfig(overrides);

        Path reportDir = tempDir.resolve("report");
        Path dataFile = tempDir.resolve("jacoco-quarkus.exec");

        ReportInfo info = new ReportInfo(false);
        info.reportDir = reportDir.toString();
        info.dataFile = dataFile;
        info.savedData.add(dataFile.toString());
        info.errorFile = reportDir.resolve("error.txt");
        info.artifactId = "test-artifact";

        // ReportCreator waits for the exec file to be written after it is constructed
        ReportCreator reportCreator = new ReportCreator(info, config);

        try (OutputStream out = Files.newOutputStream(dataFile)) {
            ExecutionDataWriter writer = new ExecutionDataWriter(out);
            writer.visitSessionInfo(new SessionInfo("test", 0L, 1L));
        }

        reportCreator.run();
        return reportDir;
    }

    private static JacocoConfig buildConfig(Map<String, String> overrides) {
        Map<String, String> values = new HashMap<>();
        values.put("quarkus.application.name", "test-app");
        values.putAll(overrides);

        SmallRyeConfig config = new SmallRyeConfigBuilder()
                .withMapping(JacocoConfig.class)
                .withSources(new PropertiesConfigSource(values, "test", 300))
                .build();
        return config.getConfigMapping(JacocoConfig.class);
    }
}
