package io.quarkus.arc.test.forkjoin;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.bootstrap.forkjoin.QuarkusForkJoinWorkerThreadFactory;
import io.quarkus.test.QuarkusExtensionTest;

public class NewWorkerClassLoaderTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(root -> root.addClass(NewWorkerClassLoaderTest.class))
            .setAllowTestClassOutsideDeployment(true);

    @Test
    void workersStartedAfterTheApplicationUseTheApplicationClassLoader() throws Exception {
        ClassLoader applicationClassLoader = Thread.currentThread().getContextClassLoader();
        AtomicReference<ClassLoader> seen = new AtomicReference<>();

        try (ForkJoinPool pool = new ForkJoinPool(1, new QuarkusForkJoinWorkerThreadFactory(), null, false)) {
            Thread submitter = new Thread(() -> {
                try {
                    seen.set(pool.submit(() -> Thread.currentThread().getContextClassLoader()).get());
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            submitter.setContextClassLoader(ClassLoader.getSystemClassLoader());
            submitter.start();
            submitter.join();
        }

        assertThat(seen.get()).isSameAs(applicationClassLoader);
    }
}
