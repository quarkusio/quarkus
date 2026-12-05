package io.quarkus.micrometer.deployment.binder;

import static io.restassured.RestAssured.when;

import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.quarkus.micrometer.test.HelloResource;
import io.quarkus.micrometer.test.PingPongResource;
import io.quarkus.micrometer.test.ServletEndpoint;
import io.quarkus.micrometer.test.Util;
import io.quarkus.micrometer.test.VertxWebEndpoint;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

public class UriTagTest {
    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withConfigurationResource("test-logging.properties")
            .overrideConfigKey("quarkus.otel.enabled", "false")
            .overrideConfigKey("quarkus.micrometer.binder-enabled-default", "false")
            .overrideConfigKey("quarkus.micrometer.binder.http-client.enabled", "true")
            .overrideConfigKey("quarkus.micrometer.binder.http-server.enabled", "true")
            .overrideConfigKey("quarkus.micrometer.binder.http-server.match-patterns", "/one=/two")
            .overrideConfigKey("quarkus.micrometer.binder.http-server.ignore-patterns", "/two")
            .overrideConfigKey("quarkus.micrometer.binder.vertx.enabled", "true")
            .overrideConfigKey("pingpong/mp-rest/url", "quarkus://vertx-http")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .withApplicationRoot((jar) -> jar
                    .addClasses(Util.class,
                            PingPongResource.class,
                            PingPongResource.PingPongRestClient.class,
                            ServletEndpoint.class,
                            VertxWebEndpoint.class,
                            HelloResource.class));

    static SimpleMeterRegistry registry = new SimpleMeterRegistry();

    @BeforeAll
    static void setRegistry() {
        registry = new SimpleMeterRegistry();
        Metrics.addRegistry(registry);
    }

    @AfterAll()
    static void removeRegistry() {
        Metrics.removeRegistry(registry);
    }

    @Test
    public void testRequestUris() throws Exception {
        RestAssured.basePath = "/";

        // Server paths (templated)
        when().get("/one").then().statusCode(200);
        when().get("/two").then().statusCode(200);
        when().get("/vertx/item/123").then().statusCode(200);
        when().get("/vertx/item/1/123").then().statusCode(200);
        when().get("/servlet/12345").then().statusCode(200);

        // Server path with no template, requested twice with a different query string
        when().get("/vertx/query?filter=a").then().statusCode(200);
        when().get("/vertx/query?filter=b").then().statusCode(200);

        // Server GET vs. HEAD methods -- templated
        when().get("/hello/one").then().statusCode(200);
        when().get("/hello/two").then().statusCode(200);
        when().head("/hello/three").then().statusCode(200);
        when().head("/hello/four").then().statusCode(200);
        when().get("/vertx/echo/thing1").then().statusCode(200);
        when().get("/vertx/echo/thing2").then().statusCode(200);
        when().head("/vertx/echo/thing3").then().statusCode(200);
        when().head("/vertx/echo/thing4").then().statusCode(200);

        // Server -> Rest client -> Server (templated)
        when().get("/ping/one").then().statusCode(200);
        when().get("/ping/two").then().statusCode(200);
        when().get("/ping/three").then().statusCode(200);
        when().get("/ping/400").then().statusCode(200);
        when().get("/ping/500").then().statusCode(200);
        when().get("/async-ping/one").then().statusCode(200);
        when().get("/async-ping/two").then().statusCode(200);
        when().get("/async-ping/three").then().statusCode(200);

        // Try to let metrics gathering finish.
        // Looking for server request timers: /vertx/item/{id}, /vertx/item/{id}/{sub}, /servlet/, /vertx/query,
        //   /ping/{message}, /async-ping/{message}, /pong/{message}, and 2 of both /hello/{message} and /vertx/echo/{msg}
        // Looking for client request: /pong/{message}
        Util.waitForMeters(registry.find("http.server.requests").timers(), 11);
        Util.waitForMeters(registry.find("http.client.requests").timers(), 1);

        System.out.println("Server paths\n" + Util.listMeters(registry, "http.server.requests"));
        System.out.println("Client paths\n" + Util.listMeters(registry, "http.client.requests"));

        // /one should map to /two, which is ignored. Neither should exist w/ timers
        Assertions.assertEquals(0, registry.find("http.server.requests").tag("uri", "/one").timers().size(),
                Util.foundServerRequests(registry, "/one is mapped to /two, which should be ignored."));
        Assertions.assertEquals(0, registry.find("http.server.requests").tag("uri", "/two").timers().size(),
                Util.foundServerRequests(registry, "/two should be ignored."));

        // URIs for server: /vertx/item/{id}, /vertx/item/{id}/{sub}, /servlet/
        Assertions.assertEquals(1, registry.find("http.server.requests").tag("uri", "/vertx/item/{id}").timers().size(),
                Util.foundServerRequests(registry,
                        "Vert.x Web template path (/vertx/item/:id) should be detected/translated to /vertx/item/{id}."));
        Assertions.assertEquals(1, registry.find("http.server.requests").tag("uri", "/vertx/item/{id}/{sub}").timers().size(),
                Util.foundServerRequests(registry,
                        "Vert.x Web template path (/vertx/item/:id/:sub) should be detected/translated to /vertx/item/{id}/{sub}."));
        Assertions.assertEquals(1, registry.find("http.server.requests").tag("uri", "/servlet").timers().size(),
                Util.foundServerRequests(registry, "Servlet path (/servlet) should be used for servlet"));

        // The query string is not part of the path, so both /vertx/query requests share one timer
        List<Timer> queryTimers = registry.find("http.server.requests").timers().stream()
                .filter(t -> String.valueOf(t.getId().getTag("uri")).startsWith("/vertx/query")).toList();
        Assertions.assertEquals(1, queryTimers.size(),
                Util.foundServerRequests(registry, "/vertx/query should be measured with a single uri tag."));
        Assertions.assertEquals("/vertx/query", queryTimers.get(0).getId().getTag("uri"),
                Util.foundServerRequests(registry, "The uri tag should be the path without the query string."));
        Assertions.assertEquals(2, queryTimers.get(0).count(),
                Util.foundServerRequests(registry, "Both /vertx/query requests should be counted by the same timer."));

        // GET and HEAD are two different methods, there should be two timers for each of these URI tag values
        Assertions.assertEquals(2, registry.find("http.server.requests").tag("uri", "/hello/{message}").timers().size(),
                Util.foundServerRequests(registry, "/hello/{message} should have two timers (GET and HEAD)."));
        Assertions.assertEquals(2, registry.find("http.server.requests").tag("uri", "/vertx/echo/{msg}").timers().size(),
                Util.foundServerRequests(registry, "/vertx/echo/{msg} should have two timers (GET and HEAD)."));

        // URIs to trigger REST request: /ping/{message}, /async-ping/{message},
        Assertions.assertEquals(1, registry.find("http.server.requests").tag("uri", "/ping/{message}").timers().size(),
                Util.foundServerRequests(registry, "/ping/{message} should be returned by JAX-RS."));
        Assertions.assertEquals(1, registry.find("http.server.requests").tag("uri", "/async-ping/{message}").timers().size(),
                Util.foundServerRequests(registry, "/async-ping/{message} should be returned by JAX-RS."));

        // Server response for /pong/{message}
        Assertions.assertEquals(1,
                registry.find("http.server.requests").tag("uri", "/pong/{message}").tag("outcome", "SUCCESS").timers().size(),
                Util.foundServerRequests(registry, "/pong/{message} with tag outcome=SUCCESS should be returned by JAX-RS."));
        Assertions.assertEquals(1,
                registry.find("http.server.requests").tag("uri", "/pong/{message}").tag("outcome", "CLIENT_ERROR").timers()
                        .size(),
                Util.foundServerRequests(registry,
                        "/pong/{message} with tag outcome=CLIENT_ERROR should be returned by JAX-RS."));
        Assertions.assertEquals(1,
                registry.find("http.server.requests").tag("uri", "/pong/{message}").tag("outcome", "SERVER_ERROR").timers()
                        .size(),
                Util.foundServerRequests(registry,
                        "/pong/{message} with tag outcome=SERVER_ERROR should be returned by JAX-RS."));

        // URI for outbound client request: /pong/{message}
        Assertions.assertEquals(1,
                registry.find("http.client.requests").tag("uri", "/pong/{message}").tag("outcome", "SUCCESS").timers().size(),
                Util.foundClientRequests(registry,
                        "/pong/{message} with tag outcome=SUCCESS should be returned by Rest client."));
        Assertions.assertEquals(1,
                registry.find("http.client.requests").tag("uri", "/pong/{message}").tag("outcome", "CLIENT_ERROR").timers()
                        .size(),
                Util.foundClientRequests(registry,
                        "/pong/{message} with tag outcome=CLIENT_ERROR should be returned by Rest client."));
        Assertions.assertEquals(1,
                registry.find("http.client.requests").tag("uri", "/pong/{message}").tag("outcome", "SERVER_ERROR").timers()
                        .size(),
                Util.foundClientRequests(registry,
                        "/pong/{message} with tag outcome=SERVER_ERROR should be returned by Rest client."));
    }
}
