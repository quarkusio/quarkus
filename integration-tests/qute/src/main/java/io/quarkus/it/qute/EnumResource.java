package io.quarkus.it.qute;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import io.quarkus.qute.TemplateInstance;

@Path("/enum")
public class EnumResource {

    @GET
    @Produces(MediaType.TEXT_PLAIN)
    public TemplateInstance get() {
        return new kind(ConnectionState.OFFLINE);
    }

    record kind(ConnectionState kind) implements TemplateInstance {
    };

    // java.lang.Enum#name() and java.lang.Enum#ordinal() must be accessible in the native image
    public enum ConnectionState {
        ONLINE,
        OFFLINE
    }

}
