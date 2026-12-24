package io.quarkus.resteasy.reactive.jackson.deployment.test;

import static io.restassured.RestAssured.with;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestStreamElementType;
import org.jboss.resteasy.reactive.common.util.RestMediaType;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.quarkus.resteasy.reactive.jackson.SecureField;
import io.quarkus.security.test.utils.TestIdentityController;
import io.quarkus.security.test.utils.TestIdentityProvider;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.mutiny.Multi;

public class SecureFieldWithMultiTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(Account.class, AccountResource.class, TestIdentityProvider.class,
                            TestIdentityController.class));

    @ParameterizedTest
    @ValueSource(strings = { "json", "sse", "ndjson", "stream-json" })
    public void testSecureFieldIsNotSerializedForAnonymousUser(String path) {
        with().get("/accounts/" + path)
                .then()
                .statusCode(200)
                .body(containsString("public-name"))
                .body(not(containsString("for-admins-only")));
    }

    @ParameterizedTest
    @ValueSource(strings = { "json", "sse", "ndjson", "stream-json" })
    public void testSecureFieldIsSerializedForAdmin(String path) {
        TestIdentityController.resetRoles().add("admin", "admin", "admin");
        with().auth().preemptive().basic("admin", "admin")
                .get("/accounts/" + path)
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
        @GET
        @Path("/json")
        @Produces(MediaType.APPLICATION_JSON)
        public Multi<Account> json() {
            return Multi.createFrom().items(new Account(), new Account());
        }

        @GET
        @Path("/sse")
        @Produces(MediaType.SERVER_SENT_EVENTS)
        @RestStreamElementType(MediaType.APPLICATION_JSON)
        public Multi<Account> sse() {
            return Multi.createFrom().items(new Account(), new Account());
        }

        @GET
        @Path("/ndjson")
        @Produces(RestMediaType.APPLICATION_NDJSON)
        public Multi<Account> ndjson() {
            return Multi.createFrom().items(new Account(), new Account());
        }

        @GET
        @Path("/stream-json")
        @Produces(RestMediaType.APPLICATION_STREAM_JSON)
        public Multi<Account> streamJson() {
            return Multi.createFrom().items(new Account(), new Account());
        }
    }
}
