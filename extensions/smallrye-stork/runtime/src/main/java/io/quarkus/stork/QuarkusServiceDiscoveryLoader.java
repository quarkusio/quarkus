package io.quarkus.stork;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.runtime.Address;
import io.quarkus.runtime.AddressResolver;
import io.smallrye.mutiny.Uni;
import io.smallrye.stork.api.ServiceDiscovery;
import io.smallrye.stork.api.ServiceInstance;
import io.smallrye.stork.api.config.ConfigWithType;
import io.smallrye.stork.api.config.ServiceConfig;
import io.smallrye.stork.impl.DefaultServiceInstance;
import io.smallrye.stork.spi.StorkInfrastructure;
import io.smallrye.stork.spi.internal.ServiceDiscoveryLoader;
import io.smallrye.stork.utils.HostAndPort;
import io.smallrye.stork.utils.ServiceInstanceIds;
import io.smallrye.stork.utils.StorkAddressUtils;

/**
 * The {@code quarkus} service discovery: a list of addresses, as the {@code static} service discovery, in which an
 * address can also reference an {@link Address} of the application, such as {@code quarkus://vertx-http/hello}.
 * <p>
 * The {@link Address} of a service of the application is only known once that service is started, so the references
 * are resolved the first time the instances are requested, and not when Stork is initialized.
 * <p>
 * Each address says whether its instance is secure: a reference to an {@link Address} with the {@code https}
 * protocol, such as {@code quarkus://vertx-https}, an address with the {@code https://} scheme, or an address without
 * a scheme on port {@code 443}. Unlike the {@code static} service discovery, there is no {@code secure} attribute,
 * which would apply to every address of the list.
 */
@ApplicationScoped
public class QuarkusServiceDiscoveryLoader implements ServiceDiscoveryLoader {

    public static final String TYPE = "quarkus";

    private static final String ADDRESS_REFERENCE_PREFIX = AddressResolver.SCHEME + "://";
    // the defaults of an address without a port, as in the static service discovery
    private static final int DEFAULT_HTTP_PORT = 80;
    private static final int DEFAULT_HTTPS_PORT = 443;

    private final Function<String, URI> resolver;

    public QuarkusServiceDiscoveryLoader() {
        this(AddressResolver::resolve);
    }

    /**
     * @param resolver resolves a reference to an {@link Address} of the application to a URL
     */
    QuarkusServiceDiscoveryLoader(Function<String, URI> resolver) {
        this.resolver = resolver;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public ServiceDiscovery createServiceDiscovery(ConfigWithType config, String serviceName, ServiceConfig serviceConfig,
            StorkInfrastructure storkInfrastructure) {
        Map<String, String> parameters = config.parameters();
        String addressList = parameters.get("address-list");
        if (addressList == null || addressList.isBlank()) {
            throw new IllegalArgumentException("No address-list configured for service " + serviceName);
        }
        return new QuarkusServiceDiscovery(serviceName, addressList, Boolean.parseBoolean(parameters.get("shuffle")),
                resolver);
    }

    private static final class QuarkusServiceDiscovery implements ServiceDiscovery {

        private final String serviceName;
        private final String addressList;
        private final boolean shuffle;
        private final Function<String, URI> resolver;
        private volatile List<ServiceInstance> instances;

        QuarkusServiceDiscovery(String serviceName, String addressList, boolean shuffle, Function<String, URI> resolver) {
            this.serviceName = serviceName;
            this.addressList = addressList;
            this.resolver = resolver;
            this.shuffle = shuffle;
        }

        @Override
        public Uni<List<ServiceInstance>> getServiceInstances() {
            return Uni.createFrom().item(this::instances);
        }

        private List<ServiceInstance> instances() {
            List<ServiceInstance> instances = this.instances;
            if (instances == null) {
                synchronized (this) {
                    instances = this.instances;
                    if (instances == null) {
                        this.instances = instances = resolveInstances();
                    }
                }
            }
            return instances;
        }

        private List<ServiceInstance> resolveInstances() {
            List<ServiceInstance> instances = new ArrayList<>();
            for (String address : addressList.split(",")) {
                address = address.trim();
                if (address.startsWith(ADDRESS_REFERENCE_PREFIX)) {
                    URI uri = resolver.apply(address);
                    // the host of a URI keeps the brackets of an IPv6 address, which Stork parses to the same host as in
                    // the static service discovery; Stork does not accept a path after a bracketed IPv6 address, so the
                    // path is taken from the URI
                    HostAndPort hostAndPort = StorkAddressUtils.parseToHostAndPort(uri.getHost() + ":" + uri.getPort(),
                            uri.getPort(), place());
                    String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? null : uri.getRawPath();
                    instances.add(instance(new HostAndPort(hostAndPort.host, hostAndPort.port, path),
                            "https".equals(uri.getScheme())));
                } else {
                    boolean https = address.startsWith(StorkAddressUtils.HTTPS_PREFIX);
                    boolean http = address.startsWith(StorkAddressUtils.HTTP_PREFIX);
                    HostAndPort hostAndPort = StorkAddressUtils.parseToHostAndPort(address,
                            https ? DEFAULT_HTTPS_PORT : DEFAULT_HTTP_PORT, place());
                    // without a scheme, the HTTPS port is secure, as in the static service discovery
                    instances.add(instance(hostAndPort, https || (!http && hostAndPort.port == DEFAULT_HTTPS_PORT)));
                }
            }
            if (shuffle) {
                Collections.shuffle(instances);
            }
            return List.copyOf(instances);
        }

        private ServiceInstance instance(HostAndPort hostAndPort, boolean secure) {
            return new DefaultServiceInstance(ServiceInstanceIds.next(), hostAndPort.host, hostAndPort.port,
                    hostAndPort.path, secure);
        }

        private String place() {
            return "service '" + serviceName + "'";
        }
    }
}
