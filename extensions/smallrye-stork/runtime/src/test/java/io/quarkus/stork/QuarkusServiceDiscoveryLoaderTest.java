package io.quarkus.stork;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.quarkus.runtime.Address;
import io.quarkus.runtime.AddressResolver;
import io.smallrye.stork.api.ServiceInstance;
import io.smallrye.stork.spi.config.SimpleServiceConfig;

class QuarkusServiceDiscoveryLoaderTest {

    private final Map<String, Address> addresses = new HashMap<>();
    private final QuarkusServiceDiscoveryLoader loader = new QuarkusServiceDiscoveryLoader(
            reference -> AddressResolver.resolve(name -> Optional.ofNullable(addresses.get(name)), reference));

    @Test
    void referenceToHttpAddressIsNotSecure() throws Exception {
        addresses.put("vertx-http", address("http", "127.0.0.1", 8081));

        assertThat(instances("quarkus://vertx-http")).singleElement().satisfies(instance -> {
            assertThat(instance.getHost()).isEqualTo("127.0.0.1");
            assertThat(instance.getPort()).isEqualTo(8081);
            assertThat(instance.getPath()).isEmpty();
            assertThat(instance.isSecure()).isFalse();
        });
    }

    @Test
    void referenceToHttpsAddressIsSecure() throws Exception {
        addresses.put("vertx-https", address("https", "127.0.0.1", 8444));

        assertThat(instances("quarkus://vertx-https")).singleElement().satisfies(instance -> {
            assertThat(instance.getPort()).isEqualTo(8444);
            assertThat(instance.isSecure()).isTrue();
        });
    }

    @Test
    void referenceKeepsThePath() throws Exception {
        addresses.put("vertx-http", address("http", "127.0.0.1", 8081));

        assertThat(instances("quarkus://vertx-http/hello")).singleElement()
                .satisfies(instance -> assertThat(instance.getPath()).contains("/hello"));
    }

    @Test
    void referenceToAnyLocalAddressResolvesToLocalhost() throws Exception {
        addresses.put("vertx-http", address("http", "0.0.0.0", 8081));

        assertThat(instances("quarkus://vertx-http")).singleElement()
                .satisfies(instance -> assertThat(instance.getHost()).isEqualTo("localhost"));
    }

    @Test
    void referenceToIpv6Address() throws Exception {
        addresses.put("vertx-http", address("http", "::1", 8081));

        assertThat(instances("quarkus://vertx-http/hello")).singleElement().satisfies(instance -> {
            assertThat(instance.getHost()).isEqualTo(instances("[::1]:8081").get(0).getHost());
            assertThat(instance.getPort()).isEqualTo(8081);
            assertThat(instance.getPath()).contains("/hello");
        });
    }

    @Test
    void addressesSayWhetherTheyAreSecure() {
        List<ServiceInstance> instances = instances(
                "https://example.com:8443, http://example.com:443, example.com:8080, example.com:443, https://example.com");

        assertThat(instances).extracting(ServiceInstance::getPort).containsExactly(8443, 443, 8080, 443, 443);
        assertThat(instances).extracting(ServiceInstance::isSecure).containsExactly(true, false, false, true, true);
    }

    @Test
    void secureAttributeIsIgnored() throws Exception {
        addresses.put("vertx-http", address("http", "127.0.0.1", 8081));

        List<ServiceInstance> instances = instances(Map.of("address-list", "quarkus://vertx-http,example.com:8080",
                "secure", "true"));

        assertThat(instances).extracting(ServiceInstance::isSecure).containsExactly(false, false);
    }

    @Test
    void mixesReferencesAndAddresses() throws Exception {
        addresses.put("vertx-http", address("http", "127.0.0.1", 8081));

        assertThat(instances("badd-url:8081,quarkus://vertx-http")).extracting(ServiceInstance::getHost)
                .containsExactly("badd-url", "127.0.0.1");
    }

    @Test
    void referencesAreResolvedWhenTheInstancesAreRequested() throws Exception {
        var discovery = loader.createServiceDiscovery(config(Map.of("address-list", "quarkus://vertx-http")), "hello",
                null, null);
        addresses.put("vertx-http", address("http", "127.0.0.1", 8081));

        assertThat(discovery.getServiceInstances().await().indefinitely()).singleElement()
                .satisfies(instance -> assertThat(instance.getPort()).isEqualTo(8081));
    }

    @Test
    void failsOnReferenceWithoutAddress() {
        assertThatIllegalStateException().isThrownBy(() -> instances("quarkus://vertx-https"))
                .withMessageContaining("vertx-https");
    }

    private List<ServiceInstance> instances(String addressList) {
        return instances(Map.of("address-list", addressList));
    }

    private List<ServiceInstance> instances(Map<String, String> parameters) {
        return loader.createServiceDiscovery(config(parameters), "hello", null, null)
                .getServiceInstances().await().indefinitely();
    }

    private static SimpleServiceConfig.SimpleServiceDiscoveryConfig config(Map<String, String> parameters) {
        return new SimpleServiceConfig.SimpleServiceDiscoveryConfig(QuarkusServiceDiscoveryLoader.TYPE, parameters);
    }

    private static Address address(String protocol, String host, int port) throws UnknownHostException {
        return Address.of(protocol, new InetSocketAddress(InetAddress.getByName(host), port));
    }
}
