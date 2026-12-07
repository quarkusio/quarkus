package io.quarkus.resteasy.reactive.jackson.deployment.test;

import static org.hamcrest.Matchers.is;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import io.restassured.RestAssured;

/**
 * Reproducer for https://github.com/quarkusio/quarkus/issues/59096
 *
 * The generated reflection-free deserializers used to bind the values of a field annotated with
 * {@code @JsonAnySetter} as {@code Object}, so a {@code Map<String, Item>} filled with maps instead of items and the
 * first read of a value threw a {@link ClassCastException}. An any-setter method was unaffected because it has a
 * parameter type to read the value type from. The subclasses run these tests with and without the generated
 * deserializers, since the two have to agree.
 */
public abstract class AbstractAnySetterFieldValueTypeTest {

    private static final String ITEMS = "{\"a\":{\"name\":\"x\",\"count\":1},\"b\":{\"name\":\"y\",\"count\":2}}";

    @Test
    public void anySetterField() {
        postItems("/any-setter/field", ITEMS);
    }

    @Test
    public void anySetterFieldOfBeanDeserializedFromATree() {
        postItems("/any-setter/owned",
                "{\"owner\":\"someone\",\"a\":{\"name\":\"x\",\"count\":1},\"b\":{\"name\":\"y\",\"count\":2}}");
    }

    @Test
    public void anySetterFieldWithGenericValueType() {
        postItems("/any-setter/grouped",
                "{\"a\":[{\"name\":\"x\",\"count\":1}],\"b\":[{\"name\":\"y\",\"count\":2}]}");
    }

    @Test
    public void anySetterMethod() {
        postItems("/any-setter/method", ITEMS);
    }

    @Test
    public void anySetterFieldRejectsAValueOfAnotherType() {
        RestAssured.given().contentType(MediaType.APPLICATION_JSON).body("{\"a\":5}")
                .post("/any-setter/field")
                .then().statusCode(400);
    }

    private static void postItems(String path, String body) {
        RestAssured.given().contentType(MediaType.APPLICATION_JSON).body(body)
                .post(path)
                .then().statusCode(200).body(is("x=1,y=2"));
    }

    public record Item(String name, int count) {
    }

    public static class Items {
        @JsonAnySetter
        private final Map<String, Item> items = new LinkedHashMap<>();

        public Map<String, Item> getItems() {
            return items;
        }
    }

    public static class Owner {
        public String owner;
    }

    /**
     * The unwrapped field rules out the streaming deserializer that {@link Items} gets, so that this bean covers the
     * tree based variant of the generated any-setter binding and {@link Items} the streaming one.
     */
    public static class OwnedItems {
        @JsonUnwrapped
        public Owner owner;

        @JsonAnySetter
        private final Map<String, Item> items = new LinkedHashMap<>();

        public Map<String, Item> getItems() {
            return items;
        }
    }

    public static class GroupedItems {
        @JsonAnySetter
        private final Map<String, List<Item>> groups = new LinkedHashMap<>();

        public Map<String, List<Item>> getGroups() {
            return groups;
        }
    }

    public static class ItemsViaMethod {
        private final Map<String, Item> items = new LinkedHashMap<>();

        @JsonAnySetter
        public void add(String name, Item item) {
            items.put(name, item);
        }

        public Map<String, Item> getItems() {
            return items;
        }
    }

    @Path("/any-setter")
    public static class ItemsResource {

        @POST
        @Path("/field")
        @Consumes(MediaType.APPLICATION_JSON)
        @Produces(MediaType.TEXT_PLAIN)
        public String field(Items items) {
            return describe(items.getItems().values());
        }

        @POST
        @Path("/owned")
        @Consumes(MediaType.APPLICATION_JSON)
        @Produces(MediaType.TEXT_PLAIN)
        public String owned(OwnedItems items) {
            return describe(items.getItems().values());
        }

        @POST
        @Path("/grouped")
        @Consumes(MediaType.APPLICATION_JSON)
        @Produces(MediaType.TEXT_PLAIN)
        public String grouped(GroupedItems items) {
            List<Item> flattened = new ArrayList<>();
            for (List<Item> group : items.getGroups().values()) {
                flattened.addAll(group);
            }
            return describe(flattened);
        }

        @POST
        @Path("/method")
        @Consumes(MediaType.APPLICATION_JSON)
        @Produces(MediaType.TEXT_PLAIN)
        public String method(ItemsViaMethod items) {
            return describe(items.getItems().values());
        }

        private static String describe(Iterable<Item> items) {
            List<String> described = new ArrayList<>();
            for (Item item : items) {
                described.add(item.name() + "=" + item.count());
            }
            described.sort(null);
            return String.join(",", described);
        }
    }
}
