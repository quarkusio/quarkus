package io.quarkus.swaggerui.deployment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

public class CustomHttpRootTest {

    private static final Pattern URL_PATTERN = Pattern.compile("\\burl: '([^']+)'");
    private static final Pattern SERVER_BASE_PATTERN = Pattern.compile("var base = new URL\\(\"([^\"]+)\"");

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.http.root-path", "/foo");

    @Test
    public void shouldUseCustomConfig() {
        String indexHtml = RestAssured.when().get("/q/swagger-ui/index.html").then().statusCode(200).extract().asString();
        assertResolvedPath(indexHtml, URL_PATTERN, "http://h/prefix/foo/q/swagger-ui/", "/prefix/foo/q/openapi");
        Matcher serverBase = SERVER_BASE_PATTERN.matcher(indexHtml);
        assertTrue(serverBase.find());
        String relativeServer = serverBase.group(1);
        assertEquals("/foo/bar/hello", operationPath("http://h/foo/q/swagger-ui/", relativeServer));
        assertEquals("/prefix/foo/bar/hello", operationPath("http://h/prefix/foo/q/swagger-ui/", relativeServer));
    }

    private static String operationPath(String pageUrl, String relativeServer) {
        return URI.create(pageUrl).resolve(relativeServer).resolve("foo/bar/hello").getPath();
    }

    private static void assertResolvedPath(String indexHtml, Pattern pattern, String pageUrl, String expectedPath) {
        Matcher matcher = pattern.matcher(indexHtml);
        assertTrue(matcher.find());
        assertEquals(expectedPath, URI.create(pageUrl).resolve(matcher.group(1)).getPath());
    }
}
