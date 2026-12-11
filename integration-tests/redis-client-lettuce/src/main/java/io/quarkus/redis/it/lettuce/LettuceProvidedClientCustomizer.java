package io.quarkus.redis.it.lettuce;

import jakarta.enterprise.context.ApplicationScoped;

import io.lettuce.core.RedisURI;
import io.quarkus.redis.lettuce.LettuceClientCustomizer;

/**
 * Names the connections of the {@code provided} client, which the configuration does not name, so that the
 * customization can be observed with {@code CLIENT GETNAME}. The other clients are left as configured.
 */
@ApplicationScoped
public class LettuceProvidedClientCustomizer implements LettuceClientCustomizer {

    static final String CLIENT_NAME = "named-by-customizer";

    @Override
    public void customize(String clientName, RedisURI uri) {
        if ("provided".equals(clientName)) {
            uri.setClientName(CLIENT_NAME);
        }
    }
}
