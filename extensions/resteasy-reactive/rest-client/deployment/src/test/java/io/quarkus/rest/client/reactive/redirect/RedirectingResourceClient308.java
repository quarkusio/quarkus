package io.quarkus.rest.client.reactive.redirect;

import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;

@Path("/redirect/308")
public interface RedirectingResourceClient308 {
    @POST
    String post();
}
