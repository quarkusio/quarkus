package io.quarkus.qute.deployment.i18n;

import static io.quarkus.qute.i18n.MessageBundle.DEFAULT_NAME;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.qute.CheckedTemplate;
import io.quarkus.qute.Engine;
import io.quarkus.qute.TemplateInstance;
import io.quarkus.qute.ValueResolver;
import io.quarkus.qute.generator.ValueResolverGenerator;
import io.quarkus.qute.i18n.Message;
import io.quarkus.qute.i18n.MessageBundle;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Tests that the implicit value resolver for a class used both in a template and as a message bundle method argument
 * contains the members used in the template as well as the members used in the message bundle expressions.
 */
public class MessageBundleImplicitValueResolverTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(MyBundle.class, ServiceHealth.class)
                    .addAsResource(new StringAsset(
                            "{#if status.degraded}degraded{/if}:{msg:failures(status.failures)}"),
                            "templates/status.txt"));

    @CheckedTemplate(basePath = "")
    record status(ServiceHealth status) implements TemplateInstance {
    }

    @Inject
    Engine engine;

    @Test
    public void testImplicitValueResolver() {
        assertThat(new status(new ServiceHealth(false, 3)).render()).isEqualTo("degraded:3 failures");

        ValueResolver statusResolver = null;
        for (ValueResolver resolver : engine.getValueResolvers()) {
            if (resolver.getClass().getName().endsWith("ServiceHealth" + ValueResolverGenerator.SUFFIX)) {
                statusResolver = resolver;
            }
        }
        assertThat(statusResolver).isNotNull();

        // Use the generated resolver in an engine without the reflection fallback
        Engine standalone = Engine.builder().addDefaults().addValueResolver(statusResolver).strictRendering(true).build();
        assertThat(standalone.parse("{status.degraded}:{status.failures}").data("status", new ServiceHealth(false, 3)).render())
                .isEqualTo("true:3");
    }

    @MessageBundle(value = DEFAULT_NAME)
    public interface MyBundle {

        @Message("{count} failures")
        String failures(long count);

    }

    public record ServiceHealth(boolean ok, long failures) {

        public boolean degraded() {
            return !ok;
        }

    }

}
