package io.quarkus.micrometer.undertow.deployment;

import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;
import io.vertx.ext.web.Router;

public class UndertowHttpPathParamLimitTest {
    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .overrideConfigKey("quarkus.micrometer.binder-enabled-default", "false")
            .overrideConfigKey("quarkus.micrometer.binder.http-server.enabled", "true")
            .overrideConfigKey("quarkus.micrometer.binder.vertx.enabled", "true")
            .withApplicationRoot((jar) -> jar
                    .addClass(Resource.class));

    static SimpleMeterRegistry registry;

    public static final int COUNT = 101;
    public static final int ARITY_LIMIT = 100;

    @BeforeAll
    static void setRegistry() {
        registry = new SimpleMeterRegistry();
        Metrics.addRegistry(registry);
    }

    @AfterAll
    static void removeRegistry() {
        Metrics.removeRegistry(registry);
    }

    @Test
    void testUnsupportedMethodsHitUriArityLimit() {
        registry.clear();
        for (int i = 0; i < COUNT; i++) {
            RestAssured.get("/programmatic").then().statusCode(200);
            RestAssured.get("/programmatic/foo-" + i).then().statusCode(200);
        }

        Assertions.assertEquals(COUNT, registry.find("http.server.requests")
                .tag("uri", "/programmatic").timers().iterator().next().count());
        Assertions.assertEquals(COUNT, registry.find("http.server.requests")
                .tag("uri", "/programmatic/{message}").timers().iterator().next().count());

        // With Undertow present, unmatched DELETE/PATCH requests fall through to the default servlet (405/501)
        for (int i = 0; i < COUNT; i++) {
            RestAssured.delete("/programmatic").then().statusCode(405);
            RestAssured.patch("/programmatic/foo-" + i).then().statusCode(501);
        }

        Assertions.assertEquals(COUNT, registry.find("http.server.requests")
                .tag("uri", "/programmatic").tag("method", "DELETE").timers().iterator().next().count());
        Assertions.assertEquals(ARITY_LIMIT - 2, registry.find("http.server.requests")
                .tag("method", "PATCH").timers().size()); // -2 because of /programmatic and /programmatic/{message}
    }

    @Singleton
    public static class Resource {
        void registerProgrammaticRoutes(@Observes Router router) {
            router.get("/programmatic").handler(rc -> rc.response().end("hello"));
            router.get("/programmatic/:message").handler(rc -> rc.response().end("hello " + rc.pathParam("message")));
        }
    }
}
