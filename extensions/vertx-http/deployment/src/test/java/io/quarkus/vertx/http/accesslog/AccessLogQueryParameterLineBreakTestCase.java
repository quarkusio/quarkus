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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.bootstrap.util.IoUtils;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

/**
 * The value of a query parameter is decoded before it is logged:
 * a line break in the value must not result in another line in the access log.
 */
public class AccessLogQueryParameterLineBreakTestCase {

    private static final Path LOG_DIRECTORY = createLogDirectory();

    @RegisterExtension
    public static QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .overrideRuntimeConfigKey("quarkus.http.access-log.enabled", "true")
            .overrideRuntimeConfigKey("quarkus.http.access-log.log-to-file", "true")
            .overrideRuntimeConfigKey("quarkus.http.access-log.base-file-name", "server")
            .overrideRuntimeConfigKey("quarkus.http.access-log.log-directory", LOG_DIRECTORY.toAbsolutePath().toString())
            .overrideRuntimeConfigKey("quarkus.http.access-log.pattern", "%s user=%{q,user}");

    private static Path createLogDirectory() {
        try {
            return Files.createTempDirectory("quarkus-tests");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @ConfigProperty(name = "quarkus.http.access-log.log-directory")
    Path logDirectory;

    @BeforeEach
    public void before() throws IOException {
        Files.createDirectories(logDirectory);
    }

    @AfterEach
    public void after() throws IOException {
        IoUtils.recursiveDelete(logDirectory);
    }

    @Test
    public void testControlCharactersInQueryParameter() {
        // a line break followed by what looks like another line of the access log
        get("/does-not-exist?user=guest%0D%0A200%20user=admin");
        // U+0085 (next line), U+2028 (line separator) and U+2029 (paragraph separator)
        get("/does-not-exist?user=a%C2%85b%E2%80%A8c%E2%80%A9d");
        // a backslash and the letter n sent by the client must not read like an escaped line break
        get("/does-not-exist?user=guest%5Cn200%0Aend");
        // several values
        get("/does-not-exist?user=a%0Ab&user=c%0Dd");
        // a value without any of these characters is logged as it is
        get("/does-not-exist?user=J%C3%BCrgen%20M");

        Awaitility.given().pollInterval(100, TimeUnit.MILLISECONDS)
                .atMost(10, TimeUnit.SECONDS)
                .untilAsserted(() -> {
                    Path path = logDirectory.resolve("server.log");
                    assertThat(path).exists();
                    List<String> lines = Files.readAllLines(path).stream().filter(line -> !line.isBlank()).toList();
                    assertThat(lines).containsExactly(
                            "404 user=guest\\r\\n200 user=admin",
                            "404 user=a\\u0085b\\u2028c\\u2029d",
                            "404 user=guest\\\\n200\\nend",
                            "404 user=[a\\nb, c\\rd]",
                            "404 user=J\u00fcrgen M");
                });
    }

    private static void get(String uri) {
        RestAssured.given().urlEncodingEnabled(false).get(uri).then().statusCode(404);
    }
}
