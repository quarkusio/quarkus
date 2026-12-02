package io.quarkus.micrometer.undertow.deployment;

import static io.restassured.RestAssured.when;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.micrometer.core.instrument.MeterRegistry;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

public class UndertowUriTagWithHttpRootTest {
    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .overrideConfigKey("quarkus.http.root-path", "/foo")
            .overrideConfigKey("quarkus.micrometer.binder-enabled-default", "false")
            .overrideConfigKey("quarkus.micrometer.binder.http-server.enabled", "true")
            .overrideConfigKey("quarkus.micrometer.binder.vertx.enabled", "true")
            .withApplicationRoot((jar) -> jar
                    .addClass(ServletEndpoint.class));

    @Inject
    MeterRegistry registry;

    @Test
    public void testServletRequestUriWithHttpRoot() throws Exception {
        RestAssured.basePath = "/";

        when().get("/foo/servlet/12345").then().statusCode(200);

        Assertions.assertEquals(1, registry.find("http.server.requests").tag("uri", "/servlet").timers().size(),
                "Servlet path (/servlet) should be used for servlet");
    }
}
