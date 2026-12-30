package io.quarkus.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import org.jboss.logmanager.ExtLogRecord;
import org.junit.jupiter.api.Test;

class LogRecordAssertionsTest {

    private static LogRecord record(String pattern, Object... params) {
        ExtLogRecord record = new ExtLogRecord(Level.FINE, pattern, ExtLogRecord.FormatStyle.PRINTF,
                LogRecordAssertionsTest.class.getName());
        record.setParameters(params);
        return record;
    }

    @Test
    void matchesPatternAndArguments() {
        List<LogRecord> records = List.of(record("Other %s", "x"), record("Some message %s", "someparam"));
        LogRecordAssertions.assertLogged(records, "Some message %s", "someparam");
        assertThat(records).anyMatch(LogRecordAssertions.withPattern("Some message %s", "someparam"));
    }

    @Test
    void matchesRecordWithoutParameters() {
        LogRecordAssertions.assertLogged(List.of(record("No params")), "No params");
        // a null parameter array is the same as no arguments
        LogRecord noArray = new LogRecord(Level.INFO, "No params");
        LogRecordAssertions.assertLogged(List.of(noArray), "No params");
    }

    @Test
    void doesNotMatchWrongArgumentOrCount() {
        LogRecord r = record("Some message %s", "someparam");
        assertThat(LogRecordAssertions.withPattern("Some message %s", "other").test(r)).isFalse();
        assertThat(LogRecordAssertions.withPattern("Some message %s").test(r)).isFalse();
        assertThat(LogRecordAssertions.withPattern("Some message %s", "someparam", "extra").test(r)).isFalse();
        assertThat(LogRecordAssertions.withPattern("Different %s", "someparam").test(r)).isFalse();
    }

    @Test
    void failureMessageShowsPatternAndActualParameters() {
        List<LogRecord> records = List.of(record("Some message %s", "actual"));
        assertThatThrownBy(() -> LogRecordAssertions.assertLogged(records, "Some message %s", "expected"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("Some message %s")
                .hasMessageContaining("expected")
                .hasMessageContaining("actual");
    }

    @Test
    void assertNotLogged() {
        List<LogRecord> records = List.of(record("Some message %s", "a"));
        LogRecordAssertions.assertNotLogged(records, "Some message %s", "b");
        assertThatThrownBy(() -> LogRecordAssertions.assertNotLogged(records, "Some message %s", "a"))
                .isInstanceOf(AssertionError.class);
    }
}
