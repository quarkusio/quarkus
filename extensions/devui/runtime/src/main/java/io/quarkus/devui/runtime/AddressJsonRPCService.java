package io.quarkus.devui.runtime;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.runtime.AddressResolver;
import io.quarkus.runtime.annotations.JsonRpcDescription;
import io.smallrye.common.annotation.NonBlocking;

/**
 * Resolves URLs that refer to a server of the application, which host and port are only known at runtime.
 */
@ApplicationScoped
public class AddressJsonRPCService {

    @NonBlocking
    @JsonRpcDescription("Resolve a quarkus:// URL to the URL where the server is listening")
    public String resolve(
            @JsonRpcDescription("The URL to resolve, such as quarkus://vertx-management/q/health") String url) {
        return AddressResolver.resolve(url).toString();
    }
}
