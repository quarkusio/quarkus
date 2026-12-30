package io.quarkus.test;

import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import java.util.logging.LogRecord;

/**
 * Helpers to assert captured {@link LogRecord}s by message <em>pattern</em> and <em>arguments</em>, instead of the
 * formatted message. The formatted message may depend on the locale, the time of day, etc., so it is not a
 * reliable thing to assert on.
 * <p>
 * Typical usage together with {@link QuarkusExtensionTest#assertLogRecords}:
 *
 * <pre>
 * &#64;RegisterExtension
 * static final QuarkusExtensionTest config = new QuarkusExtensionTest()
 *         .withApplicationRoot(jar -&gt; jar.addClass(MyBean.class))
 *         .setLogRecordPredicate(record -&gt; MyBean.class.getName().equals(record.getLoggerName()))
 *         .assertLogRecords(records -&gt; {
 *             // MyBean logs: LOG.infof("Some message %s", "someparam")
 *             LogRecordAssertions.assertLogged(records, "Some message %s", "someparam");
 *         });
 * </pre>
 *
 * The pattern is compared with {@link LogRecord#getMessage()} (exactly, as it was logged, for example
 * {@code "Some message %s"} for {@code LOG.infof("Some message %s", "someparam")}) and the arguments are compared
 * with {@link LogRecord#getParameters()}, in order, using {@link java.util.Objects#equals(Object, Object)}.
 * A record without parameters matches an empty argument list.
 */
public final class LogRecordAssertions {

    private LogRecordAssertions() {
    }

    private static boolean matches(LogRecord record, String pattern, Object... arguments) {
        if (!pattern.equals(record.getMessage())) {
            return false;
        }
        Object[] expected = arguments == null ? new Object[0] : arguments;
        return Arrays.equals(parameters(record), expected);
    }

    /**
     * @return a predicate usable in {@link QuarkusExtensionTest#setLogRecordPredicate} or in stream assertions
     */
    public static Predicate<LogRecord> withPattern(String pattern, Object... arguments) {
        return record -> matches(record, pattern, arguments);
    }

    /**
     * Asserts that at least one of the records has exactly this pattern and these arguments.
     */
    public static void assertLogged(List<LogRecord> records, String pattern, Object... arguments) {
        if (records.stream().noneMatch(withPattern(pattern, arguments))) {
            throw new AssertionError("Expected a log record with pattern \"" + pattern + "\" and arguments "
                    + Arrays.toString(arguments) + " but found: " + describe(records));
        }
    }

    /**
     * Asserts that none of the records has this pattern and these arguments.
     */
    public static void assertNotLogged(List<LogRecord> records, String pattern, Object... arguments) {
        if (records.stream().anyMatch(withPattern(pattern, arguments))) {
            throw new AssertionError("Expected no log record with pattern \"" + pattern + "\" and arguments "
                    + Arrays.toString(arguments) + " but found: " + describe(records));
        }
    }

    private static Object[] parameters(LogRecord record) {
        Object[] parameters = record.getParameters();
        return parameters == null ? new Object[0] : parameters;
    }

    private static String describe(List<LogRecord> records) {
        if (records.isEmpty()) {
            return "no records";
        }
        StringBuilder sb = new StringBuilder();
        for (LogRecord record : records) {
            sb.append("\n  [").append(record.getLevel()).append("] pattern=\"").append(record.getMessage())
                    .append("\" arguments=").append(Arrays.toString(parameters(record)));
        }
        return sb.toString();
    }
}
