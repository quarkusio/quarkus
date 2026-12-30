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
import io.smallrye.common.annotation.Identifier;

/**
 * Shared logic for the Redis client and the Redis data source deployment processors.
 */
final class RedisClientProcessorSupport {

    private RedisClientProcessorSupport() {
    }

    /**
     * Collects the clients that the injection points of the given types ask for.
     */
    static void injectedClients(
            BeanDiscoveryFinishedBuildItem beans,
            List<DotName> types,
            BiConsumer<String, Reason> clients) {
        for (InjectionPointInfo injectionPoint : beans.getInjectionPoints()) {
            if (!types.contains(injectionPoint.getRequiredType().name())) {
                continue;
            }
            String clientName = injectedClientName(injectionPoint);
            if (clientName != null) {
                clients.accept(clientName, new Reason("Injection point " + injectionPoint.getTargetInfo()));
            }
        }
    }

    /**
     * The client an injection point of a Redis type asks for: the default client, or the name from
     * {@link Identifier} or {@link RedisClientName}; {@code null} for other qualifiers, such as {@code @Any}.
     */
    private static String injectedClientName(InjectionPointInfo injectionPoint) {
        if (injectionPoint.hasDefaultedQualifier()) {
            return DEFAULT_CLIENT_NAME;
        }
        AnnotationInstance qualifier = injectionPoint.getRequiredQualifier(RedisClientProcessor.IDENTIFIER);
        if (qualifier == null) {
            qualifier = injectionPoint.getRequiredQualifier(RedisClientProcessor.REDIS_CLIENT_ANNOTATION);
        }
        return qualifier == null || qualifier.value() == null ? null : qualifier.value().asString();
    }
}
