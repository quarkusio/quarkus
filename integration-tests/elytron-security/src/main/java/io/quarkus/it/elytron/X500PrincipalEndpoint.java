package io.quarkus.it.elytron;

import javax.security.auth.x500.X500Principal;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.wildfly.security.x500.util.X500PrincipalUtil;

@Path("/x500")
public class X500PrincipalEndpoint {
    @Inject
    X500Principal x500Principal;

    @GET
    @Path("/verifyInjectedPrincipal")
    @Produces(MediaType.TEXT_PLAIN)
    public String verifyInjectedPrincipal() {
        String name = x500Principal == null ? "anonymous" : x500Principal.getName();
        return name;
    }

    @GET
    @Path("/asX500Principal")
    @Produces(MediaType.TEXT_PLAIN)
    public String asX500Principal() {
        X500Principal principal = new X500Principal("CN=Quarkus");
        X500Principal result = X500PrincipalUtil.asX500Principal(principal);
        return result == principal ? result.getName() : String.valueOf(result);
    }
}
