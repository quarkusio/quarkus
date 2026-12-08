package io.quarkus.vertx.http;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.jboss.shrinkwrap.api.asset.StringAsset;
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
            .withApplicationRoot((jar) -> jar
                    .addClasses(Routes.class)
                    .addAsResource(new StringAsset("""
                            quarkus.http.traffic-shaping.enabled=true
                            quarkus.http.traffic-shaping.max-delay=500ms
                            quarkus.http.traffic-shaping.check-interval=500ms
                            """), "application.properties"));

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
