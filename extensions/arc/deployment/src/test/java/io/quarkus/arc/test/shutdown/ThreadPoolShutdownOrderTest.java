package io.quarkus.arc.test.shutdown;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.runtime.ExecutorRecorder;
import io.quarkus.runtime.Startup;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * The core thread pool must not be shut down before CDI beans are destroyed: bean destroyers and
 * {@code @PreDestroy} callbacks are allowed to submit blocking work to it, and application work
 * still running on it must not be interrupted while the resources it uses (data sources, clients,
 * ...) are still open.
 *
 * @see <a href="https://github.com/quarkusio/quarkus/issues/58789">#58789</a>
 */
public class ThreadPoolShutdownOrderTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(root -> root.addClasses(WorkerPoolUser.class))
            .setAllowTestClassOutsideDeployment(true)
            .setAfterUndeployListener(() -> {
                assertThat(ThreadPoolShutdownOrderResults.OBSERVATIONS)
                        .containsExactly("preDestroy", "executor-available", "task-ran");
                // ... and it must still be shut down by the time the application is gone
                assertThat(Thread.getAllStackTraces().keySet())
                        .noneMatch(t -> t.getName().startsWith("executor-thread-"));
            });

    @Test
    public void test() {
    }

    @Startup
    @ApplicationScoped
    static class WorkerPoolUser {

        @PreDestroy
        void destroy() throws InterruptedException {
            ThreadPoolShutdownOrderResults.OBSERVATIONS.add("preDestroy");
            Executor executor = ExecutorRecorder.getCurrent();
            if (executor == null) {
                return;
            }
            ThreadPoolShutdownOrderResults.OBSERVATIONS.add("executor-available");
            CountDownLatch latch = new CountDownLatch(1);
            try {
                executor.execute(latch::countDown);
            } catch (RejectedExecutionException e) {
                return;
            }
            if (latch.await(10, TimeUnit.SECONDS)) {
                ThreadPoolShutdownOrderResults.OBSERVATIONS.add("task-ran");
            }
        }
    }
}
