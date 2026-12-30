package io.quarkus.redis.deployment.client;

import static io.quarkus.redis.runtime.client.config.RedisConfig.DEFAULT_CLIENT_NAME;

import java.util.List;
import java.util.function.BiConsumer;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.DotName;

import io.quarkus.arc.deployment.BeanDiscoveryFinishedBuildItem;
import io.quarkus.arc.processor.InjectionPointInfo;
import io.quarkus.redis.client.RedisClientName;
import io.quarkus.runtime.util.Reason;
import io.smallrye.config.Config;

/**
 * Shared logic for the Redis client and the Redis data source deployment processors.
 */
final class RedisClientProcessorSupport {

    private RedisClientProcessorSupport() {
    }

    /**
     * Collects the clients that the injection points of the given types ask for.
     */
    static void injectedClients(BeanDiscoveryFinishedBuildItem beans, List<DotName> types,
            RedisBuildTimeConfig buildTimeConfig, BiConsumer<String, Reason> clients) {
        boolean programmaticLookup = false;
        for (InjectionPointInfo injectionPoint : beans.getInjectionPoints()) {
            if (!types.contains(injectionPoint.getRequiredType().name())) {
                continue;
            }
            if (injectionPoint.isProgrammaticLookup()) {
                programmaticLookup = true;
            }
            String clientName = injectedClientName(injectionPoint);
            if (clientName != null) {
                clients.accept(clientName, new Reason("Injection point " + injectionPoint.getTargetInfo()));
            }
        }

        // A programmatic lookup may select any client, so the clients found in the configuration are registered
        if (programmaticLookup) {
            for (String name : RedisClientProcessor.configuredClientNames(buildTimeConfig, Config.get())) {
                clients.accept(name, new Reason("Programmatic lookup of a configured Redis client"));
            }
        }
    }

    /**
     * The client an injection point of a Redis type asks for: the default client, or the name from
     * {@link RedisClientName}; {@code null} for other qualifiers, such as {@code @Any}.
     */
    private static String injectedClientName(InjectionPointInfo injectionPoint) {
        if (injectionPoint.hasDefaultedQualifier()) {
            return DEFAULT_CLIENT_NAME;
        }
        AnnotationInstance qualifier = injectionPoint.getRequiredQualifier(RedisClientProcessor.REDIS_CLIENT_ANNOTATION);
        return qualifier == null || qualifier.value() == null ? null : qualifier.value().asString();
    }
}
