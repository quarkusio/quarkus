package io.quarkus.redis.deployment.spi;

import io.quarkus.builder.item.MultiBuildItem;
import io.quarkus.runtime.util.Reason;

/**
 * Represents a request for a Redis client to be created.
 * <p>
 * Extensions can produce this build item to indicate they need a specific Redis client, even if the application
 * has no injection point for it.
 * <p>
 * All the Redis client and data source types of a client share the same connection, so a request covers all of them.
 * <p>
 * Requests yield a {@link RedisClientDefinedBuildItem} later on.
 */
public final class RedisClientRequestBuildItem extends MultiBuildItem {

    private final String name;
    private final Reason reason;

    public RedisClientRequestBuildItem(String name, String reason) {
        this(name, new Reason(reason));
    }

    public RedisClientRequestBuildItem(String name, Reason reason) {
        this.name = name;
        this.reason = reason;
    }

    public String getName() {
        return name;
    }

    public Reason getReason() {
        return reason;
    }
}
