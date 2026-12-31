package io.quarkus.redis.lettuce.deployment.cluster;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.RedisURI;
import io.lettuce.core.cluster.ClusterClientOptions;
import io.lettuce.core.cluster.RedisClusterClient;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.lettuce.LettuceClientCustomizer;
import io.quarkus.redis.lettuce.deployment.RedisClusterTestResource;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.QuarkusTestResource;

/**
 * A {@link LettuceClientCustomizer} on a cluster client: it is called for every seed node, and gets the builder of the
 * cluster client options, holding the topology refresh the configuration set up.
 */
@QuarkusTestResource(RedisClusterTestResource.class)
public class LettuceClusterClientCustomizerTest {

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(ClusterCustomizer.class))
            .overrideConfigKey("quarkus.redis.hosts", "${redis.cluster.hosts}")
            .overrideConfigKey("quarkus.redis.client-type", "cluster");

    @Inject
    RedisDataSource ds;

    @Inject
    RedisClusterClient client;

    @Test
    void everySeedNodeIsCustomized() {
        assertThat(ClusterCustomizer.URIS).hasSize(3);
        // the nodes are connected to with the settings of the first seed
        assertThat(ds.execute("CLIENT", "GETNAME").toString()).isEqualTo("named-by-customizer");
    }

    @Test
    void theClusterOptionsAreCustomized() {
        assertThat(ClusterCustomizer.BUILDERS).containsExactly(ClusterClientOptions.Builder.class.getName());
        ClusterClientOptions options = (ClusterClientOptions) client.getOptions();
        assertThat(options.getMaxRedirects()).isEqualTo(7);
        // what the configuration set up is kept: the periodic topology refresh of topology-cache-ttl
        assertThat(options.getTopologyRefreshOptions().isPeriodicRefreshEnabled()).isTrue();
        assertThat(options.getTimeoutOptions().isTimeoutCommands()).isTrue();
    }

    @ApplicationScoped
    public static class ClusterCustomizer implements LettuceClientCustomizer {

        static final List<String> URIS = new CopyOnWriteArrayList<>();
        static final List<String> BUILDERS = new CopyOnWriteArrayList<>();

        @Override
        public void customize(String clientName, RedisURI uri) {
            URIS.add(uri.getHost() + ":" + uri.getPort());
            uri.setClientName("named-by-customizer");
        }

        @Override
        public void customize(String clientName, ClientOptions.Builder options) {
            BUILDERS.add(options.getClass().getName());
            if (options instanceof ClusterClientOptions.Builder cluster) {
                cluster.maxRedirects(7);
            }
        }
    }
}
