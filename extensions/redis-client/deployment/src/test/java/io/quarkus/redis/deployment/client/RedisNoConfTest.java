package io.quarkus.redis.deployment.client;

import jakarta.enterprise.inject.Any;
import jakarta.inject.Inject;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.arc.InjectableInstance;
import io.quarkus.test.QuarkusExtensionTest;
import io.vertx.mutiny.redis.client.RedisAPI;
import io.vertx.redis.client.Redis;

public class RedisNoConfTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class))
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false");

    @Inject
    @Any
    InjectableInstance<Redis> redis;
    @Inject
    @Any
    InjectableInstance<RedisAPI> apis;

    @Test
    public void nothingShouldBeActive() {
        // the default client exists, but it is not configured
        Assertions.assertTrue(redis.listActive().isEmpty());
        Assertions.assertTrue(apis.listActive().isEmpty());
    }
}
