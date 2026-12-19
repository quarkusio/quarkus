package io.quarkus.resteasy.reactive.server.test.testrunner;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

@Path("/guarded")
public class GuardedResource {

    @GET
    @RolesAllowed("admin")
    public String get() {
        return "guarded";
    }
}
