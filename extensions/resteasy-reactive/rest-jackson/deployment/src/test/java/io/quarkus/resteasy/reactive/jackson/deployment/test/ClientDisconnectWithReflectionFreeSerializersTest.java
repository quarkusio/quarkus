package io.quarkus.resteasy.reactive.jackson.deployment.test;

import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

public class ClientDisconnectWithReflectionFreeSerializersTest extends AbstractClientDisconnectTest {

    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(AbstractClientDisconnectTest.class, Resource.class))
            .overrideConfigKey("quarkus.rest.jackson.optimization.enable-reflection-free-serializers", "true")
            .overrideRuntimeConfigKey("quarkus.log.category.\"io.quarkus.vertx.http.runtime.QuarkusErrorHandler\".level",
                    "DEBUG");
}
