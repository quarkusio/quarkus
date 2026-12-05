package io.quarkus.grpc.client;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.grpc.LoadBalancerRegistry;
import io.grpc.NameResolverRegistry;
import io.quarkus.grpc.runtime.stork.GrpcLoadBalancerProvider;
import io.quarkus.grpc.runtime.stork.GrpcStorkServiceDiscovery;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.stork.Stork;

/**
 * Channels that an application builds with grpc-java must find the Stork name resolver and load balancer.
 */
public class StorkProvidersRegistrationTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest().withEmptyApplication();

    @Test
    void registersStorkProviders() {
        assertThat(NameResolverRegistry.getDefaultRegistry().getProviderForScheme(Stork.STORK))
                .isExactlyInstanceOf(GrpcStorkServiceDiscovery.class);
        assertThat(LoadBalancerRegistry.getDefaultRegistry().getProvider(Stork.STORK))
                .isExactlyInstanceOf(GrpcLoadBalancerProvider.class);
    }
}
