package io.quarkus.it.keycloak;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;
import io.restassured.response.Response;
import io.smallrye.jwt.build.Jwt;

/**
 * A tenant with a custom token header is resolved from the presence of this header, whatever the case of its name:
 * header names are case-insensitive and HTTP/2 clients send them in lower case.
 */
@QuarkusTest
@QuarkusTestResource(CustomOidcWiremockTestResource.class)
public class HeaderBasedTenantResolutionTest {

    private static final String PATH = "/api/users/me/custom-token-header";

    @Test
    public void headerNameAsConfigured() {
        Response response = RestAssured.given().header("X-Custom-Token", token()).get(PATH);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.asString()).contains("alice");
    }

    @Test
    public void headerNameInLowerCase() {
        Response response = RestAssured.given().header("x-custom-token", token()).get(PATH);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.asString()).contains("alice");
    }

    @Test
    public void noHeader() {
        assertThat(RestAssured.given().get(PATH).statusCode()).isEqualTo(401);
    }

    private static String token() {
        return Jwt.preferredUserName("alice")
                .groups(Set.of("user"))
                .issuer("https://server.example.com")
                .audience("https://service.example.com")
                .sign();
    }
}
