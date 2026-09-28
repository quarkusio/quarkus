package io.quarkus.it.keycloak;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;

/**
 * Protected only by the Keycloak policy enforcer: {@code /api2/*} is ENFORCING while {@code /api2/public}
 * is DISABLED. The template accepts any single segment, so a request such as {@code /api2/public%3Bx}
 * is served here if the policy enforcer checks the normalized {@code /api2/public} instead.
 */
@Path("/api2")
public class ProtectedTemplateResource {

    @GET
    @Path("{name}")
    public String get(@PathParam("name") String name) {
        return "name:" + name;
    }
}
