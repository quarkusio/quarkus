package io.quarkus.resteasy.reactive.jackson.deployment.test;

import static io.restassured.RestAssured.with;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import java.io.IOException;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.ext.Provider;
import jakarta.ws.rs.ext.WriterInterceptor;
import jakarta.ws.rs.ext.WriterInterceptorContext;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.fasterxml.jackson.annotation.JsonView;

import io.quarkus.resteasy.reactive.jackson.SecureField;
import io.quarkus.security.test.utils.TestIdentityController;
import io.quarkus.security.test.utils.TestIdentityProvider;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.http.ContentType;

public class SecureFieldWithWriterInterceptorTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(Account.class, Views.class, AccountResource.class, ViewResource.class,
                            PassThroughWriterInterceptor.class, TestIdentityProvider.class, TestIdentityController.class));

    @Test
    public void testSecureFieldIsNotSerializedForAnonymousUser() {
        with().accept(ContentType.JSON)
                .get("/account")
                .then()
                .statusCode(200)
                .header("X-Intercepted", "true")
                .body(containsString("public-name"))
                .body(not(containsString("for-admins-only")));
    }

    @Test
    public void testSecureFieldIsSerializedForAdmin() {
        TestIdentityController.resetRoles().add("admin", "admin", "admin");
        with().accept(ContentType.JSON)
                .auth().preemptive().basic("admin", "admin")
                .get("/account")
                .then()
                .statusCode(200)
                .header("X-Intercepted", "true")
                .body(containsString("public-name"))
                .body(containsString("for-admins-only"));
    }

    @Test
    public void testClassLevelJsonViewIsApplied() {
        with().accept(ContentType.JSON)
                .get("/account-view")
                .then()
                .statusCode(200)
                .header("X-Intercepted", "true")
                .body(containsString("public-name"))
                .body(not(containsString("private-notes")));
    }

    public static class Views {
        public static class Public {
        }

        public static class Private extends Public {
        }
    }

    public static class Account {
        @JsonView(Views.Public.class)
        public String name = "public-name";
        @JsonView(Views.Public.class)
        @SecureField(rolesAllowed = "admin")
        public String secret = "for-admins-only";
        @JsonView(Views.Private.class)
        public String notes = "private-notes";
    }

    @Path("/account")
    public static class AccountResource {
        @GET
        @Produces(MediaType.APPLICATION_JSON)
        public Account get() {
            return new Account();
        }
    }

    @Path("/account-view")
    @JsonView(Views.Public.class)
    public static class ViewResource {
        @GET
        @Produces(MediaType.APPLICATION_JSON)
        public Account get() {
            return new Account();
        }
    }

    @Provider
    public static class PassThroughWriterInterceptor implements WriterInterceptor {
        @Override
        public void aroundWriteTo(WriterInterceptorContext context) throws IOException, WebApplicationException {
            context.getHeaders().putSingle("X-Intercepted", "true");
            context.proceed();
        }
    }
}
