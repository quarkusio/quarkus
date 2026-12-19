package io.quarkus.redis.lettuce;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.RedisURI;

/**
 * Customizes the Lettuce clients behind the Redis data sources and the Lettuce beans, the counterpart of
 * {@link io.quarkus.redis.client.RedisOptionsCustomizer} for the Lettuce backend, which does not use the Vert.x
 * {@code RedisOptions}.
 * <p>
 * Expose a CDI bean implementing this interface and override the method(s) you need. Every customizer is called for
 * every Redis client, once when the client is created, after the {@code quarkus.redis.*} configuration has been
 * applied: a customizer sees what the configuration produced and can change it. The customizers are called in the
 * order of their priority ({@code jakarta.annotation.Priority}), the highest first, so the one with the lowest
 * priority has the last word.
 */
public interface LettuceClientCustomizer {

    /**
     * Customizes a URI the client connects to. Called for every host of the client: the only one of a standalone
     * client, the seed nodes of a cluster, the nodes of a replication client and the sentinels of a Sentinel client.
     * <p>
     * The URI carries what the configuration set: the credentials, the TLS mode, the database and the client name.
     * Set a {@link io.lettuce.core.CredentialsProvider} on it to supply credentials that change over time; unlike
     * {@link io.lettuce.core.RedisCredentialsProvider}, it does not need Project Reactor, which the extension leaves
     * out. A cluster client connects to the nodes it discovers with the settings of the first seed node, and a Sentinel
     * client to the master and the replicas with those of the first sentinel, so keep these settings the same for
     * all the URIs of a client.
     *
     * @param clientName the name of the Redis client, {@code <default>} for the default one
     * @param uri the URI, to modify in place
     */
    default void customize(String clientName, RedisURI uri) {
    }

    /**
     * Customizes the options of the client. For a cluster client, the builder is a
     * {@link io.lettuce.core.cluster.ClusterClientOptions.Builder}, which also holds the topology refresh options.
     * <p>
     * The builder carries what the configuration set: the protocol version, the bound of the command queue, the
     * socket options and the TLS material. The timeout options are not customizable: the client always applies
     * {@code quarkus.redis.timeout} to the commands, except to the blocking ones, and replaces any
     * {@link io.lettuce.core.TimeoutOptions} set here.
     *
     * @param clientName the name of the Redis client, {@code <default>} for the default one
     * @param options the builder of the client options, to modify in place
     */
    default void customize(String clientName, ClientOptions.Builder options) {
    }
}
