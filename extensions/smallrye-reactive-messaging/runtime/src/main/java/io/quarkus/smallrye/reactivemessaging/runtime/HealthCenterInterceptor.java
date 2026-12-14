package io.quarkus.smallrye.reactivemessaging.runtime;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;

import io.quarkus.smallrye.reactivemessaging.runtime.HealthCenterFilterConfig.HealthCenterConfig;
import io.quarkus.smallrye.reactivemessaging.runtime.SmallRyeReactiveMessagingRecorder.SmallRyeReactiveMessagingContext;
import io.smallrye.reactive.messaging.health.HealthReport;

@Interceptor
@HealthCenterFilter
@Priority(Interceptor.Priority.PLATFORM_BEFORE + 5)
public class HealthCenterInterceptor {

    /**
     * Prefix of the name under which {@code HealthCenter#reportApplicationFailure} reports a failure of an
     * {@code @Incoming} method, followed by {@code <bean class>#<method>}.
     */
    static final String APPLICATION_FAILURE_PREFIX = "application-";

    private final HealthCenterFilterConfig healthCenterFilterConfig;
    private final Map<String, List<String>> incomingChannelsByMethod = new HashMap<>();

    @Inject
    public HealthCenterInterceptor(HealthCenterFilterConfig healthCenterFilterConfig,
            SmallRyeReactiveMessagingContext context) {
        this.healthCenterFilterConfig = healthCenterFilterConfig;
        for (QuarkusMediatorConfiguration mediator : context.getMediatorConfigurations()) {
            List<String> incomings = mediator.getIncoming();
            if (incomings != null && !incomings.isEmpty()) {
                incomingChannelsByMethod.computeIfAbsent(mediator.methodAsString(), k -> new ArrayList<>())
                        .addAll(incomings);
            }
        }
    }

    @AroundInvoke
    public Object intercept(InvocationContext ctx) throws Exception {
        if (ctx.getMethod().getName().equals("getReadiness")) {
            HealthReport result = (HealthReport) ctx.proceed();
            return applyFilter(result, HealthCenterConfig::readinessEnabled);
        }
        if (ctx.getMethod().getName().equals("getLiveness")) {
            HealthReport result = (HealthReport) ctx.proceed();
            return applyFilter(result, HealthCenterConfig::livenessEnabled);
        }
        if (ctx.getMethod().getName().equals("getStartup")) {
            HealthReport result = (HealthReport) ctx.proceed();
            return applyFilter(result, HealthCenterConfig::startupEnabled);
        }

        return ctx.proceed();
    }

    private HealthReport applyFilter(HealthReport result, Function<HealthCenterConfig, Boolean> filterType) {
        if (healthCenterFilterConfig.health().isEmpty()) {
            return result;
        }
        HealthReport.HealthReportBuilder builder = HealthReport.builder();
        for (HealthReport.ChannelInfo channel : result.getChannels()) {
            if (isIncluded(channel.getChannel(), filterType)) {
                builder.add(channel);
            }
        }
        return builder.build();
    }

    private boolean isIncluded(String name, Function<HealthCenterConfig, Boolean> filterType) {
        Map<String, HealthCenterConfig> health = healthCenterFilterConfig.health();
        HealthCenterConfig config = health.get(name);
        if (config != null) {
            return isEnabled(config, filterType);
        }
        if (name.startsWith(APPLICATION_FAILURE_PREFIX)) {
            // A failure of an @Incoming method is filtered out when it is disabled for every channel the method consumes
            List<String> channels = incomingChannelsByMethod.getOrDefault(
                    name.substring(APPLICATION_FAILURE_PREFIX.length()), List.of());
            if (!channels.isEmpty()) {
                for (String incoming : channels) {
                    HealthCenterConfig incomingConfig = health.get(incoming);
                    if (incomingConfig == null || isEnabled(incomingConfig, filterType)) {
                        return true;
                    }
                }
                return false;
            }
        }
        return true;
    }

    private static boolean isEnabled(HealthCenterConfig config, Function<HealthCenterConfig, Boolean> filterType) {
        return config.enabled() && filterType.apply(config);
    }
}
