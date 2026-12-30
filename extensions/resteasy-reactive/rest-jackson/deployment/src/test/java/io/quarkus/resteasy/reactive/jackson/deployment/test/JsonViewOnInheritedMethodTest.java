package io.quarkus.resteasy.reactive.jackson.deployment.test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;

import java.lang.reflect.Type;
import java.util.function.BiFunction;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.fasterxml.jackson.annotation.JsonView;

import io.quarkus.resteasy.reactive.jackson.CustomSerialization;
import io.quarkus.test.QuarkusExtensionTest;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectWriter;

/**
 * A {@link JsonView} or a {@link CustomSerialization} declared on an endpoint method is applied when the method is
 * inherited from a superclass of the resource class.
 */
class JsonViewOnInheritedMethodTest {

    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(User.class, Views.class, AbstractUsers.class, InheritedUsers.class, DeclaredUsers.class,
                            OverridingUsers.class, UnquotedFields.class));

    @Test
    void methodDeclaredByTheResourceClass() {
        given().accept("application/json").get("declared")
                .then()
                .statusCode(200)
                .body(not(containsString("1")), containsString("test"));
    }

    @Test
    void methodInheritedFromTheSuperclass() {
        given().accept("application/json").get("inherited")
                .then()
                .statusCode(200)
                .body(not(containsString("1")), containsString("test"));
    }

    @Test
    void customSerializationOfMethodInheritedFromTheSuperclass() {
        given().accept("application/json").get("inherited/unquoted")
                .then()
                .statusCode(200)
                .body(equalTo("{id:1,name:\"test\"}"));
    }

    @Test
    void methodDeclaredAgainByTheResourceClass() {
        // the method of the resource class has no annotation: the one of the superclass method does not apply
        given().accept("application/json").get("overriding")
                .then()
                .statusCode(200)
                .body(containsString("1"), containsString("test"));
        given().accept("application/json").get("overriding/unquoted")
                .then()
                .statusCode(200)
                .body(equalTo("{\"id\":1,\"name\":\"test\"}"));
    }

    public abstract static class AbstractUsers {

        @GET
        @JsonView(Views.Public.class)
        public User get() {
            return User.testUser();
        }

        @GET
        @Path("unquoted")
        @CustomSerialization(UnquotedFields.class)
        public User unquoted() {
            return User.testUser();
        }
    }

    @Path("inherited")
    public static class InheritedUsers extends AbstractUsers {
    }

    @Path("overriding")
    public static class OverridingUsers extends AbstractUsers {

        @GET
        @Override
        public User get() {
            return User.testUser();
        }

        @GET
        @Path("unquoted")
        @Override
        public User unquoted() {
            return User.testUser();
        }
    }

    @Path("declared")
    public static class DeclaredUsers {

        @GET
        @JsonView(Views.Public.class)
        public User get() {
            return User.testUser();
        }
    }

    public static class UnquotedFields implements BiFunction<ObjectMapper, Type, ObjectWriter> {

        @Override
        public ObjectWriter apply(ObjectMapper objectMapper, Type type) {
            return objectMapper.writer().without(JsonWriteFeature.QUOTE_PROPERTY_NAMES);
        }
    }
}
