package io.quarkus.qute.deployment.inject;

import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.annotation.Priority;
import jakarta.enterprise.inject.Alternative;
import jakarta.enterprise.inject.Reserve;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.inject.Singleton;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.qute.Template;
import io.quarkus.test.QuarkusExtensionTest;

public class NamedBeanResolutionTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(DefaultGreeter.class, AlternativeGreeter.class, ReserveGreeting.class, Greeting.class)
                    .addAsResource(new StringAsset("{cdi:greeting.message} {cdi:greeter.name}"), "templates/greeting.html"));

    @Inject
    Template greeting;

    @Test
    void resolvesNamedBeansUsingCdiRules() {
        assertEquals("Hello Quarkus", greeting.render());
    }

    @Singleton
    @Named("greeter")
    public static class DefaultGreeter {
    }

    @Singleton
    @Named("greeter")
    @Alternative
    @Priority(1)
    public static class AlternativeGreeter {
        public String getName() {
            return "Quarkus";
        }
    }

    @Singleton
    @Named("greeting")
    @Reserve
    public static class ReserveGreeting {
    }

    @Singleton
    @Named("greeting")
    public static class Greeting {
        public String getMessage() {
            return "Hello";
        }
    }
}
