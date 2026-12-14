package io.quarkus.extest;

import static org.hamcrest.core.Is.is;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.runtime.StartupEvent;
import io.quarkus.test.QuarkusDevModeTest;
import io.restassured.RestAssured;
import io.smallrye.config.Config;
import io.vertx.ext.web.Router;

public class IndexedAdditionalLocationsDevModeTest {
    static final Path additionalProperties;

    static {
        try {
            additionalProperties = Files.createTempFile("additional", ".properties");
            Files.writeString(additionalProperties, "additional.property=1234");
            additionalProperties.toFile().deleteOnExit();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @RegisterExtension
    static final QuarkusDevModeTest TEST = new QuarkusDevModeTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(DevBean.class)
                    .addAsResource(new StringAsset("quarkus.config.locations[0]=" + additionalProperties.toUri() + "\n"),
                            "application.properties"));

    @Test
    void reloadIndexedLocation() throws Exception {
        RestAssured.when().get("/config").then()
                .statusCode(200)
                .body(is("1234"));

        Files.writeString(additionalProperties, "additional.property=5678");

        RestAssured.when().get("/config").then()
                .statusCode(200)
                .body(is("5678"));
    }

    @ApplicationScoped
    public static class DevBean {
        @Inject
        Router router;
        @Inject
        Config config;

        public void register(@Observes StartupEvent ev) {
            router.get("/config").handler(rc -> rc.response().end(config.getValue("additional.property", String.class)));
        }
    }
}
