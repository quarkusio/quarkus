package io.quarkus.resteasy.reactive.jackson.deployment.test;

import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

public class AnySetterFieldValueTypeWithReflectionFreeSerializersTest extends AbstractAnySetterFieldValueTypeTest {

    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(Item.class, Items.class, Owner.class, OwnedItems.class,
                    GroupedItems.class, MultivaluedItems.class, NestedItems.class, OwnedNestedItems.class,
                    GroupedItemsViaMethod.class, ItemsViaMethod.class, ItemsResource.class))
            .overrideConfigKey("quarkus.rest.jackson.optimization.enable-reflection-free-serializers", "true");
}
