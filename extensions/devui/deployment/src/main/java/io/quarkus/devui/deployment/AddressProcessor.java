package io.quarkus.devui.deployment;

import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.devjsonrpc.spi.JsonRPCProvidersBuildItem;
import io.quarkus.devui.runtime.AddressJsonRPCService;
import io.quarkus.devui.spi.page.ExternalPageBuilder;

public class AddressProcessor {

    /**
     * Used by {@link ExternalPageBuilder#url(String)} to resolve {@code quarkus://} URLs.
     */
    @BuildStep
    JsonRPCProvidersBuildItem registerJsonRpcService() {
        return new JsonRPCProvidersBuildItem("devui-address", AddressJsonRPCService.class);
    }
}
