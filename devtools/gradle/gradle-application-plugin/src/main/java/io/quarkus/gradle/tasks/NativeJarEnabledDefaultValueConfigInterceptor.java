package io.quarkus.gradle.tasks;

import io.smallrye.config.ConfigSourceInterceptor;
import io.smallrye.config.ConfigSourceInterceptorContext;
import io.smallrye.config.ConfigValue;
import io.smallrye.config.Converters;

/**
 * Adjust the default value of {@code quarkus.package.jar.enabled} to {@code false} if native is enabled.
 * <p>
 * The Gradle plugin can only output either a native executable or a JAR package. Without this, building a native
 * executable with {@code -Dquarkus.native.enabled=true} fails unless {@code quarkus.package.jar.enabled=false} is also
 * set. An explicitly configured {@code quarkus.package.jar.enabled} is kept as is.
 */
class NativeJarEnabledDefaultValueConfigInterceptor implements ConfigSourceInterceptor {

    @Override
    public ConfigValue getValue(ConfigSourceInterceptorContext context, String name) {
        ConfigValue configValue = context.proceed(name);

        if (!"quarkus.package.jar.enabled".equals(name)) {
            return configValue;
        }
        if (configValue != null && !configValue.isDefault()) {
            return configValue;
        }

        ConfigValue nativeEnabled = context.proceed("quarkus.native.enabled");
        boolean isNative = nativeEnabled != null && nativeEnabled.getValue() != null
                && Boolean.TRUE.equals(Converters.getImplicitConverter(Boolean.class).convert(nativeEnabled.getValue()));

        if (isNative) {
            return ConfigValue.builder()
                    .withName(name)
                    .withValue("false")
                    .withConfigSourceName("NativeJarEnabledDefaultValueConfigInterceptor")
                    .build();
        }

        return configValue;
    }
}
