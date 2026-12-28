package io.quarkus.cache.test.deployment;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.logging.LogRecord;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

public class NoSplitPackageTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .setLogRecordPredicate(record -> record.getLoggerName().endsWith("SplitPackageProcessor"))
            .assertLogRecords(records -> assertEquals(List.of(), records.stream().map(LogRecord::getMessage).toList()));

    @Test
    public void testNoSplitPackageWarning() {
        // The assertion is done via assertLogRecords above.
    }
}
