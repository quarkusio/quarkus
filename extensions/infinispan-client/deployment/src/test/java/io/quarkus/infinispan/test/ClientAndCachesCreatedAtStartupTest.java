package io.quarkus.infinispan.test;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Default;
import jakarta.inject.Inject;

import org.infinispan.client.hotrod.RemoteCache;
import org.infinispan.client.hotrod.RemoteCacheManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.arc.Arc;
import io.quarkus.arc.ArcContainer;
import io.quarkus.arc.InjectableContext;
import io.quarkus.arc.InstanceHandle;
import io.quarkus.infinispan.client.Remote;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Checks that the startup creates the {@link RemoteCacheManager} of the Dev Services client and the {@link RemoteCache}
 * beans before the application uses them.
 */
public class ClientAndCachesCreatedAtStartupTest {

    @Inject
    @Remote("cache1")
    RemoteCache<String, String> cache1;

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withConfigurationResource("empty-application-infinispan-client.properties");

    @Test
    public void clientAndCachesExistBeforeFirstUse() {
        ArcContainer container = Arc.container();
        InjectableContext applicationContext = container.getActiveContext(ApplicationScoped.class);

        InstanceHandle<RemoteCacheManager> client = container.select(RemoteCacheManager.class, Default.Literal.INSTANCE)
                .getHandle();
        assertThat(applicationContext.get(client.getBean())).isNotNull();

        int caches = 0;
        for (InstanceHandle<RemoteCache> cache : container.select(RemoteCache.class, Any.Literal.INSTANCE).handles()) {
            assertThat(applicationContext.get(cache.getBean())).isNotNull();
            caches++;
        }
        assertThat(caches).isEqualTo(1);
    }
}
