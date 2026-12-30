package org.jboss.resteasy.reactive.server.vertx.test.matching;

import static io.restassured.RestAssured.given;
import static org.hamcrest.CoreMatchers.is;

import java.util.function.Supplier;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;

import org.jboss.resteasy.reactive.server.vertx.test.framework.ResteasyReactiveUnitTest;
import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * Reproduces https://github.com/quarkusio/quarkus/issues/59311
 *
 * A resource class declares both a resource method and a sub-resource locator on the exact same
 * path template ({@code @GET @Path("{id}")} and {@code @Path("{id}")}). Requests to the exact
 * path must reach the resource method; requests to deeper sub-paths must reach the locator.
 */
public class SharedTemplateSubresourceLocatorTest {

    @RegisterExtension
    static ResteasyReactiveUnitTest test = new ResteasyReactiveUnitTest()
            .setArchiveProducer(new Supplier<>() {
                @Override
                public JavaArchive get() {
                    return ShrinkWrap.create(JavaArchive.class)
                            .addClass(ItemsResource.class)
                            .addClass(ItemSub.class);
                }
            });

    @Test
    public void testResourceMethodHandlesExactPath() {
        given()
                .when().get("/items/1")
                .then()
                .statusCode(200)
                .body(is("item 1"));
    }

    @Test
    public void testLocatorHandlesDeeperPath() {
        given()
                .when().get("/items/1/child")
                .then()
                .statusCode(200)
                .body(is("child"));
    }

    @Path("items")
    public static class ItemsResource {

        @GET
        @Path("{id}")
        @Produces("text/plain")
        public String get(@PathParam("id") String id) {
            return "item " + id;
        }

        @Path("{id}")
        public ItemSub sub(@PathParam("id") String id) {
            return new ItemSub();
        }
    }

    @Produces("text/plain")
    public static class ItemSub {

        @GET
        @Path("child")
        public String child() {
            return "child";
        }
    }
}
