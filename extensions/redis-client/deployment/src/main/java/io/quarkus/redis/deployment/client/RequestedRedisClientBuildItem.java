package io.quarkus.redis.deployment.client;

import io.quarkus.builder.item.MultiBuildItem;

/**
 * Request the creation of the Redis client with the given name.
 *
 * @deprecated Use {@link io.quarkus.redis.deployment.spi.RedisClientRequestBuildItem} instead.
 */
@Deprecated(forRemoval = true, since = "4.1")
public final class RequestedRedisClientBuildItem extends MultiBuildItem {

    public final String name;

    public RequestedRedisClientBuildItem(String name) {
        this.name = name;
    }

}
