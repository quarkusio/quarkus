package io.quarkus.vertx.http;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;
import io.vertx.ext.web.Router;

/**
 * Verifies that traffic shaping durations shorter than one second are not truncated to zero.
 */
public class TrafficShapingSubSecondDurationTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar.addClasses(Routes.class))
            .overrideConfigKey("quarkus.http.traffic-shaping.enabled", "true")
            .overrideConfigKey("quarkus.http.traffic-shaping.max-delay", "500ms")
            .overrideConfigKey("quarkus.http.traffic-shaping.check-interval", "500ms");

    @Test
    public void testSubSecondDurations() {
        assertThat(RestAssured.get("/hello").asString()).isEqualTo("hello");
    }

    @ApplicationScoped
    public static class Routes {

        void register(@Observes Router router) {
            router.get("/hello").handler(rc -> rc.response().end("hello"));
        }
    }
}
