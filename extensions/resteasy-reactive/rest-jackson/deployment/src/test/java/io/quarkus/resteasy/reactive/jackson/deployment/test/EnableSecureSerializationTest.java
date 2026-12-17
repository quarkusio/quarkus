package io.quarkus.resteasy.reactive.jackson.deployment.test;

import static io.restassured.RestAssured.with;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.resteasy.reactive.jackson.EnableSecureSerialization;
import io.quarkus.resteasy.reactive.jackson.SecureField;
import io.quarkus.security.test.utils.TestIdentityController;
import io.quarkus.security.test.utils.TestIdentityProvider;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.http.ContentType;

/**
 * {@link EnableSecureSerialization} must be honoured for the methods whose return type does not tell
 * what is going to be serialized.
 */
public class EnableSecureSerializationTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(Account.class, AccountResource.class, TestIdentityProvider.class,
                            TestIdentityController.class));

    @Test
    public void testResponseWithoutProduces() {
        assertSecured("/accounts/response");
    }

    @Test
    public void testObject() {
        assertSecured("/accounts/object");
    }

    @Test
    public void testArray() {
        assertSecured("/accounts/array");
    }

    private static void assertSecured(String path) {
        with().accept(ContentType.JSON)
                .get(path)
                .then()
                .statusCode(200)
                .body(containsString("public-name"))
                .body(not(containsString("for-admins-only")));
        TestIdentityController.resetRoles().add("admin", "admin", "admin");
        with().accept(ContentType.JSON)
                .auth().preemptive().basic("admin", "admin")
                .get(path)
                .then()
                .statusCode(200)
                .body(containsString("public-name"))
                .body(containsString("for-admins-only"));
    }

    public static class Account {
        public String name = "public-name";
        @SecureField(rolesAllowed = "admin")
        public String secret = "for-admins-only";
    }

    @Path("/accounts")
    public static class AccountResource {

        @EnableSecureSerialization
        @GET
        @Path("response")
        public Response response() {
            return Response.ok(new Account()).type(MediaType.APPLICATION_JSON).build();
        }

        @EnableSecureSerialization
        @GET
        @Path("object")
        @Produces(MediaType.APPLICATION_JSON)
        public Object object() {
            return new Account();
        }

        @EnableSecureSerialization
        @GET
        @Path("array")
        @Produces(MediaType.APPLICATION_JSON)
        public Account[] array() {
            return new Account[] { new Account() };
        }
    }
}
