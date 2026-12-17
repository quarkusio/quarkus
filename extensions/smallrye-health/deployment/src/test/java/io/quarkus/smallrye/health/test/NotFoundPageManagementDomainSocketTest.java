package io.quarkus.smallrye.health.test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;

import java.nio.file.Path;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusDevModeTest;

/**
 * A domain socket has no URL, so the not found page shows only the path of the management endpoints.
 */
@DisabledOnOs(OS.WINDOWS)
class NotFoundPageManagementDomainSocketTest {
    // The path of a domain socket has a maximum length, which java.io.tmpdir may exceed
    private static final Path SOCKET = Path.of("/tmp", "quarkus-not-found-" + ProcessHandle.current().pid() + ".sock");

    @RegisterExtension
    static final QuarkusDevModeTest TEST = new QuarkusDevModeTest()
            .withApplicationRoot(jar -> jar.addAsResource(new StringAsset("""
                    quarkus.management.enabled=true
                    quarkus.management.host-enabled=false
                    quarkus.management.domain-socket-enabled=true
                    quarkus.management.domain-socket=%s
                    """.formatted(SOCKET)), "application.properties"));

    @Test
    void managementEndpointsShowPath() {
        given().accept("application/json")
                .get("/does-not-exist")
                .then()
                .statusCode(404)
                .body("'Additional endpoints'.uri", hasItem("/q/health"));
    }

    @Test
    void htmlPageDoesNotLinkToMainServer() {
        given().accept("text/html")
                .get("/does-not-exist")
                .then()
                .statusCode(404)
                .body(containsString("/q/health"))
                .body(not(containsString("http://localhost:8080/q/health")));
    }
}
