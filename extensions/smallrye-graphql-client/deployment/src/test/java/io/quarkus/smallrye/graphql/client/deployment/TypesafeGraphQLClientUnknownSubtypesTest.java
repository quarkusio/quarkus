package io.quarkus.smallrye.graphql.client.deployment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import jakarta.inject.Inject;
import jakarta.json.bind.annotation.JsonbSubtype;
import jakarta.json.bind.annotation.JsonbTypeInfo;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;

import org.jboss.shrinkwrap.api.asset.EmptyAsset;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.graphql.api.Union;
import io.smallrye.graphql.client.typesafe.api.GraphQLClientApi;

/**
 * This test verifies that if <code>quarkus.smallrye-graphql-client.CLIENT_NAME.ignore-unknown-subtypes=true</code>
 * is set, then the typesafe client, instead of throwing an exception, ignores an object if its type is not declared as a
 * subtype of the union.
 */
public class TypesafeGraphQLClientUnknownSubtypesTest {

    static String url = "http://" + System.getProperty("quarkus.http.host", "localhost") + ":"
            + System.getProperty("quarkus.http.test-port", "8081") + "/animals-graphql-endpoint";

    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addAsResource(
                            new StringAsset(
                                    "quarkus.smallrye-graphql-client.ignoring.url=" + url + "\n" +
                                            "quarkus.smallrye-graphql-client.ignoring.ignore-unknown-subtypes=true\n" +
                                            "quarkus.smallrye-graphql-client.failing.url=" + url + "\n"),
                            "application.properties")
                    .addClasses(MockGraphQLEndpoint.class, IgnoringClientApi.class, FailingClientApi.class, Animal.class,
                            Cat.class)
                    .addAsManifestResource(EmptyAsset.INSTANCE, "beans.xml"));

    @Path("/animals-graphql-endpoint")
    @Produces("application/json")
    @Consumes("application/json")
    public static class MockGraphQLEndpoint {
        @POST
        public String returnAnimals() {
            return """
                    {
                      "data": {
                        "animals": [
                          { "__typename": "Dog" },
                          { "__typename": "Cat", "name": "Tom" }
                        ]
                      }
                    }
                    """;
        }
    }

    @GraphQLClientApi(configKey = "ignoring")
    interface IgnoringClientApi {
        List<Animal> animals();
    }

    @GraphQLClientApi(configKey = "failing")
    interface FailingClientApi {
        List<Animal> animals();
    }

    @Union
    @JsonbTypeInfo(key = "__typename", value = @JsonbSubtype(alias = "Cat", type = Cat.class))
    public interface Animal {
    }

    public static class Cat implements Animal {
        public String name;
    }

    @Inject
    IgnoringClientApi ignoringClient;

    @Inject
    FailingClientApi failingClient;

    @Test
    public void ignoringUnknownSubtype() {
        List<Animal> animals = ignoringClient.animals();
        assertEquals(1, animals.size());
        assertEquals("Tom", ((Cat) animals.get(0)).name);
    }

    @Test
    public void failingOnUnknownSubtypeByDefault() {
        RuntimeException exception = assertThrows(RuntimeException.class, () -> failingClient.animals());
        assertTrue(exception.getMessage().contains("Dog"), exception.getMessage());
    }
}
