package io.quarkus.scheduler.common.runtime.util;

import java.time.Duration;
import java.time.ZoneId;
import java.util.OptionalLong;

import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;

import io.quarkus.arc.Arc;
import io.quarkus.runtime.configuration.DurationConverter;
import io.quarkus.scheduler.Scheduled;
import io.smallrye.config.Config;
import io.smallrye.config.ConfigValue;

/**
 * Utilities class for scheduler extensions.
 */
public final class SchedulerUtils {

    private SchedulerUtils() {
    }

    /**
     * Parse the `@Scheduled(delayed = "")` field into milliseconds.
     *
     * @param scheduled annotation
     * @return returns the duration in milliseconds.
     */
    public static long parseDelayedAsMillis(Scheduled scheduled) {
        String value = lookUpPropertyValue(scheduled.delayed());
        return parseDurationAsMillis(scheduled, value, "delayed");
    }

    /**
     * Parse the `@Scheduled(every = "")` field into milliseconds.
     *
     * @param scheduled annotation
     * @return returns the duration in milliseconds or {@link OptionalLong#empty()} if the expression evaluates to "off" or
     *         "disabled".
     */
    public static OptionalLong parseEveryAsMillis(Scheduled scheduled) {
        String value = lookUpPropertyValue(scheduled.every());
        OptionalLong optionalMillis = OptionalLong.empty();
        if (!isOff(value)) {
            optionalMillis = OptionalLong.of(parseDurationAsMillis(scheduled, value, "every"));
        }
        return optionalMillis;
    }

    /**
     * Parse the `@Scheduled(executionMaxDelay = "")` value into milliseconds.
     *
     * @param scheduled annotation
     * @return returns the duration in milliseconds or {@link OptionalLong#empty()} if the expression evaluates to "off" or
     *         "disabled".
     */
    public static OptionalLong parseExecutionMaxDelayAsMillis(Scheduled scheduled) {
        String value = lookUpPropertyValue(scheduled.executionMaxDelay());
        if (value.isBlank()) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(parseDurationAsMillis(scheduled, value, "executionMaxDelay"));
    }

    /**
     * Parse the `@Scheduled(overdueGracePeriod = "")` field into milliseconds.
     *
     * @param scheduled annotation
     * @return returns the duration.
     */
    public static Duration parseOverdueGracePeriod(Scheduled scheduled, Duration defaultDuration) {
        String value = lookUpPropertyValue(scheduled.overdueGracePeriod());
        if (value.isEmpty()) {
            return defaultDuration;
        }
        return parseDuration(scheduled, value, "overdueGracePeriod");
    }

    public static boolean isOff(String value) {
        return value != null && (value.equalsIgnoreCase("off") || value.equalsIgnoreCase("disabled"));
    }

    /**
     * Looks up the property value by checking whether the value is a configuration key and resolves it if so.
     *
     * @param propertyValue property value to look up.
     * @return the resolved property value.
     */
    public static String lookUpPropertyValue(String propertyValue) {
        String value = propertyValue.stripLeading();
        if (!value.isEmpty() && isConfigValue(value)) {
            value = resolvePropertyExpression(adjustExpressionSyntax(value));
        }
        return value;
    }

    public static boolean isConfigValue(String val) {
        return isSimpleConfigValue(val) || isConfigExpression(val);
    }

    public static ZoneId parseCronTimeZone(Scheduled scheduled) {
        String timeZone = lookUpPropertyValue(scheduled.timeZone());
        return timeZone.equals(Scheduled.DEFAULT_TIMEZONE) ? null : ZoneId.of(timeZone);
    }

    public static <T> T instantiateBeanOrClass(Class<T> type) {
        Instance<T> instance = Arc.container().select(type, Any.Literal.INSTANCE);
        if (instance.isAmbiguous()) {
            throw new IllegalArgumentException("Multiple beans match the type: " + type);
        } else if (instance.isUnsatisfied()) {
            try {
                return type.getConstructor().newInstance();
            } catch (Exception e) {
                throw new IllegalStateException("Unable to instantiate the class: " + type);
            }
        } else {
            return instance.get();
        }
    }

    private static boolean isSimpleConfigValue(String val) {
        val = val.trim();
        return val.startsWith("{") && val.endsWith("}");
    }

    /**
     * Converts "{property}" to "${property}" for backwards compatibility
     */
    private static String adjustExpressionSyntax(String val) {
        if (isSimpleConfigValue(val)) {
            return '$' + val;
        }
        return val;
    }

    /**
     * Expands the configuration expressions in the specified value.
     */
    private static String resolvePropertyExpression(String expr) {
        Config config = Config.get();
        ConfigValue expanded = config.expandExpression(expr);
        if (expanded.hasProblems()) {
            // throws the exception that describes the expression that could not be expanded
            return config.convertValue(expanded, config.requireConverter(String.class));
        }
        return expanded.getValue();
    }

    private static boolean isConfigExpression(String val) {
        if (val == null) {
            return false;
        }
        int exprStart = val.indexOf("${");
        int exprEnd = -1;
        if (exprStart >= 0) {
            exprEnd = val.indexOf('}', exprStart + 2);
        }
        return exprEnd > 0;
    }

    private static long parseDurationAsMillis(Scheduled scheduled, String value, String memberName) {
        return Math.abs(parseDuration(scheduled, value, memberName).toMillis());
    }

    private static Duration parseDuration(Scheduled scheduled, String value, String memberName) {
        try {
            return DurationConverter.parseDuration(value);
        } catch (Exception e) {
            throw new IllegalStateException("Invalid " + memberName + "() expression on: " + scheduled, e);
        }
    }
}
