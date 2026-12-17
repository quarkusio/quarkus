package io.quarkus.resteasy.reactive.server.test.multipart;

import static org.hamcrest.Matchers.equalTo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;
import io.restassured.builder.MultiPartSpecBuilder;
import io.restassured.specification.MultiPartSpecification;

/**
 * A part without a file name is a file part when its media type is listed in
 * {@code quarkus.http.body.multipart.file-content-types}, whatever the case of the header and its parameters.
 */
public class FileContentTypesMatchingTest {

    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar.addClasses(FileContentTypesMatchingResource.class))
            .overrideConfigKey("quarkus.http.body.multipart.file-content-types", "text/xml");

    @Test
    public void listedContentTypeIsMatchedWithParametersAndIgnoringCase() {
        RestAssured.given()
                .multiPart(part("exact", "text/xml"))
                .multiPart(part("withParameter", "text/xml; charset=UTF-8"))
                .multiPart(part("upperCase", "Text/XML"))
                .multiPart(part("other", "text/plain"))
                .accept("text/plain")
                .when()
                .post("/file-content-types")
                .then()
                .statusCode(200)
                .body(equalTo("exact,upperCase,withParameter"));
    }

    /**
     * {@return a part without a file name, with the given content type}
     */
    private static MultiPartSpecification part(String name, String contentType) {
        return new MultiPartSpecBuilder(name + " content").controlName(name).mimeType(contentType).build();
    }
}
