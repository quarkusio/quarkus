package io.quarkus.vertx.http.accesslog;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.awaitility.Awaitility;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.bootstrap.util.IoUtils;
import io.quarkus.security.test.utils.TestIdentityController;
import io.quarkus.security.test.utils.TestIdentityProvider;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

/**
 * The name of the principal comes from the credentials or from a token:
 * a line break in the name must not result in another line in the access log.
 */
public class AccessLogRemoteUserLineBreakTestCase {

    private static final Path LOG_DIRECTORY = createLogDirectory();

    @RegisterExtension
    public static QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar.addClasses(TestIdentityProvider.class, TestIdentityController.class))
            .overrideConfigKey("quarkus.http.auth.basic", "true")
            .overrideRuntimeConfigKey("quarkus.http.access-log.enabled", "true")
            .overrideRuntimeConfigKey("quarkus.http.access-log.log-to-file", "true")
            .overrideRuntimeConfigKey("quarkus.http.access-log.base-file-name", "server")
            .overrideRuntimeConfigKey("quarkus.http.access-log.log-directory", LOG_DIRECTORY.toAbsolutePath().toString())
            .overrideRuntimeConfigKey("quarkus.http.access-log.pattern", "%s user=%u");

    private static Path createLogDirectory() {
        try {
            return Files.createTempDirectory("quarkus-tests");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @ConfigProperty(name = "quarkus.http.access-log.log-directory")
    Path logDirectory;

    @BeforeAll
    public static void setupUsers() {
        TestIdentityController.resetRoles()
                .add("guest\n200 user=admin", "secret", "user")
                .add("John M", "secret", "user");
    }

    @BeforeEach
    public void before() throws IOException {
        Files.createDirectories(logDirectory);
    }

    @AfterEach
    public void after() throws IOException {
        IoUtils.recursiveDelete(logDirectory);
    }

    @Test
    public void testControlCharactersInPrincipalName() {
        // a line break followed by what looks like another line of the access log
        get("guest\n200 user=admin");
        // a name without control characters is logged as it is
        get("John M");

        Awaitility.given().pollInterval(100, TimeUnit.MILLISECONDS)
                .atMost(10, TimeUnit.SECONDS)
                .untilAsserted(() -> {
                    Path path = logDirectory.resolve("server.log");
                    assertThat(path).exists();
                    List<String> lines = Files.readAllLines(path).stream().filter(line -> !line.isBlank()).toList();
                    assertThat(lines).containsExactly(
                            "404 user=guest\\n200 user=admin",
                            "404 user=John M");
                });
    }

    private static void get(String user) {
        RestAssured.given().auth().preemptive().basic(user, "secret").get("/does-not-exist").then().statusCode(404);
    }
}
