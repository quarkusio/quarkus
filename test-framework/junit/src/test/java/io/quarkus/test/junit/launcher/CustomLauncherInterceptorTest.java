package io.quarkus.test.junit.launcher;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.ref.WeakReference;

import org.eclipse.microprofile.config.spi.ConfigProviderResolver;
import org.junit.jupiter.api.Test;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;

import io.smallrye.config.SmallRyeConfigBuilder;

class CustomLauncherInterceptorTest {

    /**
     * Gradle opens the launcher session and runs the discovery in separate calls, and restores the TCCL after each of them.
     */
    @Test
    void discoveryLoaderIsReleasedWhenTheContextClassLoaderIsRestoredBeforeDiscovery() throws Exception {
        ClassLoader original = Thread.currentThread().getContextClassLoader();
        try {
            WeakReference<ClassLoader> discoveryLoader = discoverAfterRestoring(original);
            for (int i = 0; i < 10 && discoveryLoader.get() != null; i++) {
                System.gc();
                Thread.sleep(50);
            }
            assertThat(discoveryLoader.get()).isNull();
        } finally {
            Thread.currentThread().setContextClassLoader(original);
        }
    }

    private static WeakReference<ClassLoader> discoverAfterRestoring(ClassLoader original) {
        CustomLauncherInterceptor interceptor = new CustomLauncherInterceptor();
        LauncherDiscoveryRequest request = LauncherDiscoveryRequestBuilder.request().build();

        interceptor.launcherDiscoveryStarted(request);
        ClassLoader discoveryLoader = Thread.currentThread().getContextClassLoader();
        assertThat(discoveryLoader).isInstanceOf(DiscoveryClassLoader.class);
        ConfigProviderResolver.instance().registerConfig(new SmallRyeConfigBuilder().build(), discoveryLoader);

        Thread.currentThread().setContextClassLoader(original);
        interceptor.launcherDiscoveryStarted(request);
        interceptor.launcherDiscoveryFinished(request);
        return new WeakReference<>(discoveryLoader);
    }
}
