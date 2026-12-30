package io.quarkus.resteasy.reactive.jackson.deployment.test;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import io.restassured.RestAssured;

/**
 * A {@link JsonIgnoreProperties} declared on a superclass is honoured, and the generated serializers must give the same
 * result as the serializers of Jackson.
 */
public abstract class AbstractSuperclassJsonIgnorePropertiesTest {

    @Test
    public void propertyIgnoredByTheSuperclassIsNotSerialized() {
        RestAssured.get("/accounts/savings")
                .then()
                .statusCode(200)
                .body(containsString("public-name"))
                .body(containsString("public-rate"))
                .body(not(containsString("internal-notes")));
    }

    @Test
    public void annotationOfTheSubclassReplacesTheOneOfTheSuperclass() {
        // Jackson uses the annotation of the most specific class only
        RestAssured.get("/accounts/checking")
                .then()
                .statusCode(200)
                .body(containsString("public-name"))
                .body(containsString("internal-notes"))
                .body(not(containsString("internal-limit")));
    }

    @JsonIgnoreProperties({ "notes" })
    public static class BaseAccount {
        public String name = "public-name";
        public String notes = "internal-notes";
    }

    public static class SavingsAccount extends BaseAccount {
        public String rate = "public-rate";
    }

    @JsonIgnoreProperties({ "limit" })
    public static class CheckingAccount extends BaseAccount {
        public String limit = "internal-limit";
    }

    @Path("/accounts")
    public static class AccountResource {

        @GET
        @Path("savings")
        @Produces(MediaType.APPLICATION_JSON)
        public SavingsAccount savings() {
            return new SavingsAccount();
        }

        @GET
        @Path("checking")
        @Produces(MediaType.APPLICATION_JSON)
        public CheckingAccount checking() {
            return new CheckingAccount();
        }
    }
}
