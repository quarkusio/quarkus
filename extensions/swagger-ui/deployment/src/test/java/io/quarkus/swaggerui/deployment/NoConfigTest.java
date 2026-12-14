package io.quarkus.swaggerui.deployment;

import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.devui.spi.DevContextBuildItem;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

public class NoConfigTest {

    private static final Pattern URL_PATTERN = Pattern.compile("\\burl: '([^']+)'");
    private static final Pattern SERVER_BASE_PATTERN = Pattern.compile("var base = new URL\\(\"([^\"]+)\"");
    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withEmptyApplication()
            .addBuildChainCustomizer(builder -> builder
                    .addBuildStep(context -> context.produce(new DevContextBuildItem("/proxy/8080")))
                    .produces(DevContextBuildItem.class)
                    .build());

    @Test
    public void shouldUseDefaultConfig() {
        String indexHtml = RestAssured.when().get("/q/swagger-ui/index.html").then().statusCode(200).extract().asString();
        assertResolvedPath(indexHtml, URL_PATTERN, "http://h/prefix/q/swagger-ui/", "/prefix/q/openapi");
        assertResolvedPath(indexHtml, SERVER_BASE_PATTERN, "http://h/prefix/q/swagger-ui/", "/prefix/");
        assertTrue(indexHtml.contains("/proxy/8080/q/swagger-ui/oauth2-redirect.html"));
        assertTrue(indexHtml.contains("id='swaggerUiLogoLink' href='.'"));
        assertTrue(indexHtml.contains("id='swaggerUiTitleLink' href='.'"));
        assertTrue(indexHtml.contains("usePkceWithAuthorizationCodeGrant: true"));
        assertFalse(indexHtml.contains("nonce"));
    }

    private static void assertResolvedPath(String indexHtml, Pattern pattern, String pageUrl, String expectedPath) {
        Matcher matcher = pattern.matcher(indexHtml);
        assertTrue(matcher.find());
        assertEquals(expectedPath, URI.create(pageUrl).resolve(matcher.group(1)).getPath());
    }

    @Test
    public void shouldRedirectToRelativePath() {
        RestAssured.given().redirects().follow(false)
                .when().get("/q/swagger-ui")
                .then().statusCode(302).header("Location", equalTo("swagger-ui/"));
    }
}
