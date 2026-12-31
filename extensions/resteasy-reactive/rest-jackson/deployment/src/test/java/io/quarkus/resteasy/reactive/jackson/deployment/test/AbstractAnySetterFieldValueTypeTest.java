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
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import io.restassured.RestAssured;

/**
 * Reproducer for https://github.com/quarkusio/quarkus/issues/59096
 *
 * The generated reflection-free deserializers used to bind the values of a field annotated with
 * {@code @JsonAnySetter} as {@code Object}, so a {@code Map<String, Item>} filled with maps instead of items and the
 * first read of a value threw a {@link ClassCastException}. An any-setter method lost the generics of its value
 * parameter the same way. A value type the generator cannot name at build time, or a map whose values are not its
 * second type argument, has to leave the bean to Jackson. The subclasses run these tests with and without the
 * generated deserializers, since the two have to agree.
 */
public abstract class AbstractAnySetterFieldValueTypeTest {

    private static final String ITEMS = "{\"a\":{\"name\":\"x\",\"count\":1},\"b\":{\"name\":\"y\",\"count\":2}}";
    private static final String GROUPED_ITEMS = "{\"a\":[{\"name\":\"x\",\"count\":1}],\"b\":[{\"name\":\"y\",\"count\":2}]}";
    private static final String NESTED_ITEMS = "{\"a\":[[{\"name\":\"x\",\"count\":1}]],\"b\":[[{\"name\":\"y\",\"count\":2}]]}";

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
        postItems("/any-setter/grouped", GROUPED_ITEMS);
    }

    @Test
    public void anySetterFieldOfAMapWhoseValuesAreNotItsSecondTypeArgument() {
        postItems("/any-setter/multivalued", GROUPED_ITEMS);
    }

    @Test
    public void anySetterFieldWithAValueTypeTheGeneratorCannotName() {
        postItems("/any-setter/nested", NESTED_ITEMS);
    }

    @Test
    public void anySetterFieldWithAValueTypeTheGeneratorCannotNameDeserializedFromATree() {
        postItems("/any-setter/owned-nested", "{\"owner\":\"someone\"," + NESTED_ITEMS.substring(1));
    }

    @Test
    public void anySetterMethod() {
        postItems("/any-setter/method", ITEMS);
    }

    @Test
    public void anySetterMethodWithGenericValueType() {
        postItems("/any-setter/grouped-method", GROUPED_ITEMS);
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

    public static class MultivaluedItems {
        @JsonAnySetter
        private final MultivaluedMap<String, Item> groups = new MultivaluedHashMap<>();

        public MultivaluedMap<String, Item> getGroups() {
            return groups;
        }
    }

    public static class NestedItems {
        @JsonAnySetter
        private final Map<String, List<Item[]>> groups = new LinkedHashMap<>();

        public Map<String, List<Item[]>> getGroups() {
            return groups;
        }
    }

    /**
     * The tree based counterpart of {@link NestedItems}: the constructor parameter rules out the streaming
     * deserializer. It does not use {@code @JsonUnwrapped} like {@link OwnedItems}, because the generated
     * deserializer of {@link Owner} cannot unwrap, and Jackson would use it when it binds this bean itself.
     */
    public static class OwnedNestedItems {
        private final String owner;

        @JsonCreator
        public OwnedNestedItems(@JsonProperty("owner") String owner) {
            this.owner = owner;
        }

        public String getOwner() {
            return owner;
        }

        @JsonAnySetter
        private final Map<String, List<Item[]>> groups = new LinkedHashMap<>();

        public Map<String, List<Item[]>> getGroups() {
            return groups;
        }
    }

    public static class GroupedItemsViaMethod {
        private final Map<String, List<Item>> groups = new LinkedHashMap<>();

        @JsonAnySetter
        public void add(String name, List<Item> group) {
            groups.put(name, group);
        }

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
            return describe(flatten(items.getGroups()));
        }

        @POST
        @Path("/multivalued")
        @Consumes(MediaType.APPLICATION_JSON)
        @Produces(MediaType.TEXT_PLAIN)
        public String multivalued(MultivaluedItems items) {
            return describe(flatten(items.getGroups()));
        }

        @POST
        @Path("/nested")
        @Consumes(MediaType.APPLICATION_JSON)
        @Produces(MediaType.TEXT_PLAIN)
        public String nested(NestedItems items) {
            return describe(flattenArrays(items.getGroups()));
        }

        @POST
        @Path("/owned-nested")
        @Consumes(MediaType.APPLICATION_JSON)
        @Produces(MediaType.TEXT_PLAIN)
        public String ownedNested(OwnedNestedItems items) {
            if (!"someone".equals(items.getOwner())) {
                return "owner not bound: " + items.getOwner();
            }
            return describe(flattenArrays(items.getGroups()));
        }

        @POST
        @Path("/grouped-method")
        @Consumes(MediaType.APPLICATION_JSON)
        @Produces(MediaType.TEXT_PLAIN)
        public String groupedMethod(GroupedItemsViaMethod items) {
            return describe(flatten(items.getGroups()));
        }

        @POST
        @Path("/method")
        @Consumes(MediaType.APPLICATION_JSON)
        @Produces(MediaType.TEXT_PLAIN)
        public String method(ItemsViaMethod items) {
            return describe(items.getItems().values());
        }

        private static List<Item> flatten(Map<String, List<Item>> groups) {
            List<Item> flattened = new ArrayList<>();
            for (List<Item> group : groups.values()) {
                flattened.addAll(group);
            }
            return flattened;
        }

        private static List<Item> flattenArrays(Map<String, List<Item[]>> groups) {
            List<Item> flattened = new ArrayList<>();
            for (List<Item[]> group : groups.values()) {
                for (Item[] items : group) {
                    flattened.addAll(List.of(items));
                }
            }
            return flattened;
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
