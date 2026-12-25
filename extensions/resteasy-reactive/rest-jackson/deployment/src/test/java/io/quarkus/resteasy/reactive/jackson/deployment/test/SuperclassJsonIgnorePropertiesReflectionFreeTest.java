package io.quarkus.resteasy.reactive.jackson.deployment.test;

import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

public class SuperclassJsonIgnorePropertiesReflectionFreeTest extends AbstractSuperclassJsonIgnorePropertiesTest {

    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(BaseAccount.class, SavingsAccount.class, CheckingAccount.class,
                    AccountResource.class))
            .overrideConfigKey("quarkus.rest.jackson.optimization.enable-reflection-free-serializers", "true");
}
