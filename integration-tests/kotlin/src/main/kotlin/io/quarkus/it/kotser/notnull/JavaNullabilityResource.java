package io.quarkus.it.kotser.notnull;

import java.util.Map;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestQuery;
import org.jetbrains.annotations.NotNull;

@Path("/kotlin-nullability/java-jetbrains")
public class JavaNullabilityResource {

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public Map<String, String> value(@RestQuery @NotNull String name) {
        return Map.of("value", name == null ? "missing" : name);
    }
}
