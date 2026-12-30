package io.quarkus.redis.deployment.spi;

import io.quarkus.builder.item.MultiBuildItem;

/**
 * Represents a Redis client that has been determined to exist.
 * <p>
 * Each client appears at most once. The client and data source beans of the client are registered.
 * <p>
 * Produced from {@link RedisClientRequestBuildItem}, from the injection points of the application and from the build
 * time configuration of the clients.
 */
public final class RedisClientDefinedBuildItem extends MultiBuildItem {

    private static final String DEFAULT_CLIENT_NAME = "<default>";

    private final String name;

    public RedisClientDefinedBuildItem(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

    public boolean isDefault() {
        return DEFAULT_CLIENT_NAME.equals(name);
    }
}
