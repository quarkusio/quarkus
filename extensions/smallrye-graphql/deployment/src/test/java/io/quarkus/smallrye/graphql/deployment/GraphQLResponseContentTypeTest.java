package io.quarkus.smallrye.graphql.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import org.eclipse.microprofile.graphql.GraphQLApi;
import org.eclipse.microprofile.graphql.Query;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;
import io.restassured.response.Response;

/**
 * The content type of a response is one of the supported media types, with the charset the response is encoded with:
 * the other parameters of the Accept header of the request are not sent back.
 */
public class GraphQLResponseContentTypeTest extends AbstractGraphQLTest {

    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar.addClasses(HelloApi.class));

    @Test
    public void supportedMediaTypesAreSentBackWithTheirCharset() {
        assertThat(contentType("application/json")).isEqualTo("application/json");
        assertThat(contentType("application/json;charset=UTF-8")).isEqualTo("application/json; charset=UTF-8");
        assertThat(contentType("application/graphql-response+json; charset=utf-8"))
                .isEqualTo("application/graphql-response+json; charset=utf-8");
        assertThat(contentType("application/graphql+json")).isEqualTo("application/graphql+json");
        assertThat(contentType("application/json;charset=CP1250")).isEqualTo("application/json; charset=CP1250");
    }

    @Test
    public void otherParametersAreNotSentBack() {
        assertThat(contentType("application/json;charset=UTF-8;foo=bar")).isEqualTo("application/json; charset=UTF-8");
        assertThat(contentType("application/json;foo=bar")).isEqualTo("application/json");
        assertThat(contentType("application/graphql-response+json;foo=\"bar\";charset=CP1250"))
                .isEqualTo("application/graphql-response+json; charset=CP1250");
    }

    @Test
    public void unknownCharsetIsNotUsed() {
        Response response = post("application/json;charset=bogus");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.header("Content-Type")).isEqualTo("application/json; charset=UTF-8");
        assertThat(response.asString()).contains("\"hello\":\"hello\"");
    }

    private String contentType(String accept) {
        Response response = post(accept);
        assertThat(response.statusCode()).as(accept).isEqualTo(200);
        assertThat(response.asString()).as(accept).contains("\"hello\":\"hello\"");
        return response.header("Content-Type");
    }

    private Response post(String accept) {
        return RestAssured.given()
                .header("Accept", accept)
                .contentType("application/json")
                .body(getPayload("{ hello }"))
                .post("/graphql");
    }

    @GraphQLApi
    public static class HelloApi {

        @Query
        public String hello() {
            return "hello";
        }
    }
}
