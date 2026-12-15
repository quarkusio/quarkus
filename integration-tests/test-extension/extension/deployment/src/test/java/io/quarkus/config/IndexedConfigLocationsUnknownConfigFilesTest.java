package io.quarkus.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

class IndexedConfigLocationsUnknownConfigFilesTest {
    static final Path locationDirectory;

    static {
        try {
            locationDirectory = Files.createTempDirectory("indexed-locations");
            Files.writeString(locationDirectory.resolve("application.yaml"), "");
            locationDirectory.toFile().deleteOnExit();
            locationDirectory.resolve("application.yaml").toFile().deleteOnExit();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addAsResource(new StringAsset("quarkus.config.locations[0]=" + locationDirectory.toUri() + "\n"),
                            "application.properties"))
            .setLogRecordPredicate(record -> record.getLevel().intValue() >= Level.WARNING.intValue())
            .assertLogRecords(logRecords -> {
                List<LogRecord> unknownConfigFiles = logRecords.stream()
                        .filter(l -> l.getMessage().startsWith("Unrecognized configuration file"))
                        .toList();
                assertEquals(1, unknownConfigFiles.size());
                assertTrue(unknownConfigFiles.get(0).getParameters()[0].toString()
                        .contains(locationDirectory.resolve("application.yaml").toString()));
            });

    @Test
    void unknownConfigFilesInIndexedLocation() {

    }
}
