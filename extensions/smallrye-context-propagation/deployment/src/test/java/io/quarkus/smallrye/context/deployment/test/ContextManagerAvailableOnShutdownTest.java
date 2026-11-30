package io.quarkus.smallrye.context.deployment.test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.runtime.Startup;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.context.SmallRyeContextManagerProvider;

/**
 * Beans are destroyed while the application shuts down, and that destruction can use context propagation
 * (for example the final flush of the OpenTelemetry exporters). The context manager must therefore still be
 * available when beans are destroyed.
 */
public class ContextManagerAvailableOnShutdownTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(root -> root.addClass(DestroyedBean.class))
            .setAllowTestClassOutsideDeployment(true)
            .setAfterUndeployListener(() -> {
                assertTrue(ShutdownState.DESTROYED.get(), "The bean was not destroyed");
                assertNotNull(ShutdownState.MANAGER_ON_DESTROY.get(),
                        "The context manager was already released when beans were destroyed");
            });

    @Test
    public void test() {
        // the assertions run once the application is stopped, see setAfterUndeployListener
    }

    @Startup
    @ApplicationScoped
    static class DestroyedBean {

        @PreDestroy
        void destroy() {
            ShutdownState.DESTROYED.set(true);
            ShutdownState.MANAGER_ON_DESTROY.set(SmallRyeContextManagerProvider.getManager());
        }
    }
}
