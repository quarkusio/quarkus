package io.quarkus.vertx.http.deployment;

import io.quarkus.builder.item.MultiBuildItem;

/**
 * Marker build item to allow cross-origin requests from pages served by the management interface to the main HTTP server.
 * This enables CORS, so requests from any other origin that is not configured are rejected.
 * <p>
 * This is only meant for development mode, for instance to call the application from a Swagger UI that is served by the
 * management interface.
 */
public final class AllowManagementOriginBuildItem extends MultiBuildItem {
}
