package io.quarkus.rest.client.reactive.runtime;

import java.util.stream.Collectors;

import org.jboss.logging.Logger;

import io.smallrye.config.Config;
import io.smallrye.config.ConfigValidationException;
import io.smallrye.config.ConfigValue;

public class ConfigUtils {

    private static final Logger log = Logger.getLogger(ConfigUtils.class);

    /**
     * Interpolates the given expression, for example {@code ${config.property.name}}, {@code ${name:default}} or
     * {@code prefix-${config.property.name}}.
     *
     * @param expression the expression to interpolate
     * @param required whether the expression is required to be present in the configuration
     * @return null if the resulting expression is empty, otherwise the interpolated expression
     */
    @SuppressWarnings("unused")
    public static String interpolate(String expression, boolean required) {
        ConfigValue expanded = Config.get().expandExpression(expression);
        if (expanded.hasProblems()) {
            String message = String.format("Failed to expand %s from the application configuration: %s. "
                    + "Please provide the missing values, e.g. in your application.properties", expression,
                    expanded.getProblems().stream()
                            .map(ConfigValidationException.Problem::getMessage)
                            .collect(Collectors.joining(", ")));
            if (required) {
                throw new IllegalArgumentException(message);
            }
            log.warn(message);
            return null;
        }
        String value = expanded.getValue();
        return value.isEmpty() ? null : value;
    }
}
