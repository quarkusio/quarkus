package io.quarkus.vertx.http.devmode;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import java.util.Map;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.eclipse.microprofile.config.spi.ConfigSource;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusDevModeTest;
import io.vertx.ext.web.Router;

public class RecoverFromFailedStartOnConfiguredPortTest {

    private static final int PORT = 8095;

    @RegisterExtension
    static final QuarkusDevModeTest test = new QuarkusDevModeTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(FailedStartupEndpoint.class, ApplicationConfigSource.class)
                    .addAsResource(new StringAsset("quarkus.http.port=" + PORT), "application.properties")
                    .addAsServiceProvider(ConfigSource.class, ApplicationConfigSource.class))
            .setAllowFailedStart(true);

    @Test
    void recoveryServerUsesConfiguredPort() {
        given().port(PORT).when().get("/recovered").then().statusCode(500);

        test.modifySourceFile(RecoverFromFailedStartOnConfiguredPortTest.class,
                s -> s.replace("boolean fail = true;\n", "boolean fail = false;\n"));

        given().port(PORT).when().get("/recovered").then().statusCode(200).body(equalTo("recovered"));
    }

    @ApplicationScoped
    public static class FailedStartupEndpoint {

        void addRoute(@Observes Router router) {
            boolean fail = true;
            if (fail) {
                throw new IllegalStateException("startup failure");
            }
            router.route("/recovered")
                    .produces("text/plain")
                    .handler(rc -> rc.response().end("recovered"));
        }
    }

    public static class ApplicationConfigSource implements ConfigSource {
        private static final Map<String, String> PROPERTIES = Map.of("application.config.source", "value");

        @Override
        public Set<String> getPropertyNames() {
            return PROPERTIES.keySet();
        }

        @Override
        public String getValue(String propertyName) {
            return PROPERTIES.get(propertyName);
        }

        @Override
        public String getName() {
            return ApplicationConfigSource.class.getName();
        }
    }
}
