package io.quarkus.kafka.client.runtime;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

import io.quarkus.arc.DefaultBean;
import io.quarkus.kafka.client.tls.QuarkusKafkaSslEngineFactory;
import io.quarkus.runtime.ApplicationConfig;
import io.smallrye.common.annotation.Identifier;
import io.smallrye.config.Config;

@Singleton
public class KafkaRuntimeConfigProducer {

    public static final String TLS_CONFIG_NAME_KEY = "tls-configuration-name";
    private static final String TLS_CONFIG_NAME_KEY_NORMALIZED = "tls.configuration.name";

    // not "kafka.", because we also inspect env vars, which start with "KAFKA_"
    private static final String CONFIG_PREFIX = "kafka";
    private static final String UI_CONFIG_PREFIX = CONFIG_PREFIX + ".ui";
    private static final String GROUP_ID = "group.id";

    @Produces
    @DefaultBean
    @Singleton
    @Identifier("default-kafka-broker")
    public Map<String, Object> createKafkaRuntimeConfig(Config config, ApplicationConfig app) {
        Map<String, Object> result = new HashMap<>();

        for (String propertyName : config.getPropertyNames()) {
            String propertyNameLowerCase = propertyName.toLowerCase(Locale.ROOT);
            if (propertyNameLowerCase.startsWith(UI_CONFIG_PREFIX)) {
                config.getOptionalValue(propertyName, String.class).orElse("");
            }
            if (!propertyNameLowerCase.startsWith(CONFIG_PREFIX) || propertyNameLowerCase.startsWith(UI_CONFIG_PREFIX)) {
                continue;
            }
            if (propertyNameLowerCase.length() <= CONFIG_PREFIX.length()) {
                continue;
            }
            // Replace _ by . - This is because Kafka properties tend to use . and env variables use _ for every special
            // character. So, replace _ with .
            String effectivePropertyName = propertyNameLowerCase.substring(CONFIG_PREFIX.length() + 1).toLowerCase(Locale.ROOT)
                    .replace("_", ".");
            String value = config.getOptionalValue(propertyName, String.class).orElse("");
            // Normalize both property names for comparison (replace hyphens with dots)
            // This ensures both YAML properties (kafka.tls-configuration-name) and
            // environment variables (KAFKA_TLS_CONFIGURATION_NAME) are matched correctly
            if (effectivePropertyName.equals(TLS_CONFIG_NAME_KEY) ||
                    effectivePropertyName.equals(TLS_CONFIG_NAME_KEY_NORMALIZED)) {
                result.put(TLS_CONFIG_NAME_KEY, value);
                result.put("ssl.engine.factory.class", QuarkusKafkaSslEngineFactory.class.getName());
            } else {
                result.put(effectivePropertyName, value);
            }
        }

        if (!result.containsKey(GROUP_ID) && app.name().isPresent()) {
            result.put(GROUP_ID, app.name().get());
        }

        return result;
    }

}
