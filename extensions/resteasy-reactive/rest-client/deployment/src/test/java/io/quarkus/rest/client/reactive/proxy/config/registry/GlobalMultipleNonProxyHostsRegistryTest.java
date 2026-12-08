package io.quarkus.rest.client.reactive.proxy.config.registry;

import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.rest.client.reactive.proxy.AbstractGlobalNonProxyTest;
import io.quarkus.rest.client.reactive.proxy.Client1;
import io.quarkus.rest.client.reactive.proxy.ViaHeaderReturningResource;
import io.quarkus.test.QuarkusExtensionTest;

public class GlobalMultipleNonProxyHostsRegistryTest extends AbstractGlobalNonProxyTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(Client1.class, ViaHeaderReturningResource.class))
            .overrideRuntimeConfigKey("quarkus.proxy.host", "localhost")
            .overrideRuntimeConfigKey("quarkus.proxy.port", "8182")
            .overrideRuntimeConfigKey("quarkus.proxy.non-proxy-hosts", "example.com,localhost")
            .overrideRuntimeConfigKey("quarkus.rest-client.client1.url", "http://localhost:${quarkus.http.test-port:8081}/");

}
