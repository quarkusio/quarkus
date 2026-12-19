package io.quarkus.info.deployment;

import io.quarkus.builder.item.SimpleBuildItem;
import io.quarkus.vertx.http.deployment.NonApplicationRootPathBuildItem;

/**
 * The info endpoint. Only available if the endpoint is enabled.
 */
public final class InfoEndpointBuildItem extends SimpleBuildItem {

    private final String url;

    InfoEndpointBuildItem(String url) {
        this.url = url;
    }

    /**
     * @return the URL to link to the endpoint
     * @see NonApplicationRootPathBuildItem#resolveManagementUrl(String)
     */
    public String getUrl() {
        return url;
    }
}
