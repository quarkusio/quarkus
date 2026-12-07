package io.quarkus.vertx.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.runtime.Startup;
import io.quarkus.test.QuarkusExtensionTest;
import io.vertx.core.Vertx;

public class VertxShutdownOrderTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(root -> root.addClasses(VertxUserBean.class))
            .setAllowTestClassOutsideDeployment(true)
            .setAfterUndeployListener(() -> {
                assertThat(VertxShutdownOrderResults.OBSERVATIONS)
                        .containsExactly("preDestroy", "context-manager-alive", "vertx-ran", "vertx-completed");
            });

    @Test
    public void test() {
    }

    @Startup
    @ApplicationScoped
    public static class VertxUserBean {

        @Inject
        Vertx vertx;

        @PreDestroy
        void destroy() throws Exception {
            VertxShutdownOrderResults.OBSERVATIONS.add("preDestroy");

            // Verify SmallRye ThreadContext is still available and not released
            try {
                io.smallrye.context.SmallRyeThreadContext currentContext = (io.smallrye.context.SmallRyeThreadContext) io.smallrye.context.SmallRyeThreadContext
                        .getCurrentThreadContextOrDefaultContexts();
                if (currentContext != null) {
                    VertxShutdownOrderResults.OBSERVATIONS.add("context-manager-alive");
                }
            } catch (Throwable t) {
                VertxShutdownOrderResults.OBSERVATIONS.add("context-error: " + t.getClass().getName());
            }

            CountDownLatch latch = new CountDownLatch(1);
            try {
                vertx.runOnContext(v -> {
                    VertxShutdownOrderResults.OBSERVATIONS.add("vertx-ran");
                    latch.countDown();
                });
                if (latch.await(10, TimeUnit.SECONDS)) {
                    VertxShutdownOrderResults.OBSERVATIONS.add("vertx-completed");
                }
            } catch (Throwable t) {
                VertxShutdownOrderResults.OBSERVATIONS.add("error: " + t.getClass().getName());
            }
        }
    }
}
