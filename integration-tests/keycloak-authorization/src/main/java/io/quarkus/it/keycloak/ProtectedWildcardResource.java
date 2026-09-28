package io.quarkus.it.keycloak;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;

/**
 * Protected only by the Keycloak policy enforcer: {@code /api2/*} is ENFORCING and the Keycloak
 * resource "API" has no permissions. The wildcard path accepts any suffix, so a request with an
 * ambiguous path such as {@code /api2/wildcard/..;/..;/api/public} would be served here if it
 * were not rejected before the policy enforcer runs.
 */
@Path("/api2/wildcard")
public class ProtectedWildcardResource {

    @GET
    @Path("{path:.*}")
    public String get(@PathParam("path") String path) {
        return "wildcard:" + path;
    }
}
