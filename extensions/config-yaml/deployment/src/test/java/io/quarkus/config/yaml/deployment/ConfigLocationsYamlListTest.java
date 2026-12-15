package io.quarkus.config.yaml.deployment;

import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.inject.Inject;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.config.ConfigMapping;

public class ConfigLocationsYamlListTest {
    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClass(Greeting.class)
                    .addAsResource(new StringAsset("""
                            quarkus:
                              config:
                                locations:
                                  - extra-a.properties
                                  - extra-b.properties
                            """), "application.yaml")
                    .addAsResource(new StringAsset("greeting.a=from extra-a\n"), "extra-a.properties")
                    .addAsResource(new StringAsset("greeting.b=from extra-b\n"), "extra-b.properties"));

    @Inject
    Greeting greeting;

    @Test
    void locationsAsYamlList() {
        assertEquals("from extra-a", greeting.a());
        assertEquals("from extra-b", greeting.b());
    }

    @ConfigMapping(prefix = "greeting")
    public interface Greeting {
        String a();

        String b();
    }
}
