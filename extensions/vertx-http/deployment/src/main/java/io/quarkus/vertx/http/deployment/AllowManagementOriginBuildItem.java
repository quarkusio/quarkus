package io.quarkus.vertx.http.deployment;

import io.quarkus.builder.item.MultiBuildItem;

/**
 * Marker build item to allow cross-origin requests from pages served by the management interface to the main HTTP
 * server, for instance to call the application from a Swagger UI that is served by the management interface.
 * <p>
 * The origin of the management interface is added to the origins allowed by the CORS filter of the main HTTP server
 * ({@code quarkus.http.cors}). This enables the CORS filter of the main HTTP server, so requests from any other origin
 * that is not configured are rejected. The CORS filter of the management interface ({@code quarkus.management.cors})
 * is not changed.
 * <p>
 * This build item only has effect in development mode. It is ignored in any other mode.
 */
public final class AllowManagementOriginBuildItem extends MultiBuildItem {
}
