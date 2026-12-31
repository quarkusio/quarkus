package io.quarkus.vertx.http;

import static org.assertj.core.api.Assertions.assertThat;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

public class StaticResourcesContentEncodingTest {

    @RegisterExtension
    final static QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .add(new StringAsset("quarkus.http.static-resources.content-encoding=ISO-8859-1\n"),
                            "application.properties")
                    .add(new StringAsset("hello"), "META-INF/resources/file.txt"));

    @Test
    public void shouldUseConfiguredContentEncoding() {
        String contentType = RestAssured.when().get("/file.txt")
                .then()
                .statusCode(200)
                .extract().contentType();
        assertThat(contentType).isEqualToIgnoringCase("text/plain;charset=ISO-8859-1");
    }

}
