package io.quarkus.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.inject.Inject;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.config.ConfigMapping;

class IndexedConfigLocationsTest {
    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClass(Greeting.class)
                    .addAsResource(new StringAsset("""
                            quarkus.config.locations[0]=extra-a.properties
                            quarkus.config.locations[1]=extra-b.properties
                            %test.quarkus.config.locations[2]=extra-c.properties
                            """), "application.properties")
                    .addAsResource(new StringAsset("greeting.a=from extra-a\n"), "extra-a.properties")
                    .addAsResource(new StringAsset("greeting.b=from extra-b\n"), "extra-b.properties")
                    .addAsResource(new StringAsset("greeting.c=from extra-c\n"), "extra-c.properties"));

    @Inject
    Greeting greeting;

    @Test
    void indexedLocations() {
        assertEquals("from extra-a", greeting.a());
        assertEquals("from extra-b", greeting.b());
        // from the test profile
        assertEquals("from extra-c", greeting.c());
    }

    @ConfigMapping(prefix = "greeting")
    public interface Greeting {
        String a();

        String b();

        String c();
    }
}
