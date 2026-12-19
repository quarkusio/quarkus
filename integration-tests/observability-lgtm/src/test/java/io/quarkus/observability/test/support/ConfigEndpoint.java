package io.quarkus.observability.test.support;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import io.smallrye.config.Config;

@Path("/config")
public class ConfigEndpoint {
    @GET
    @Produces(MediaType.TEXT_PLAIN)
    @Path("/grafana")
    public String grafana() {
        return config("grafana.endpoint");
    }

    @GET
    @Produces(MediaType.TEXT_PLAIN)
    @Path("/prometheus")
    public String prometheus() {
        return config("prometheus.endpoint");
    }

    @GET
    @Produces(MediaType.TEXT_PLAIN)
    @Path("/tempo")
    public String tempo() {
        return config("tempo-mcp.endpoint");
    }

    private static String config(String name) {
        return Config.get().getValue(name, String.class);
    }
}
