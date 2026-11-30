package io.quarkus.it.rest.client.multipart;

import java.io.IOException;
import java.util.List;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.EntityPart;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.jboss.resteasy.reactive.PartType;
import org.jboss.resteasy.reactive.RestForm;

@Path("/multipart-response")
public class MultipartResponseResource {

    @POST
    @Path("/pojo")
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    @Produces(MediaType.MULTIPART_FORM_DATA)
    public EchoBody pojo(EchoBody body) {
        return body;
    }

    @GET
    @Path("/entity-parts")
    @Produces(MediaType.MULTIPART_FORM_DATA)
    public Response entityParts() throws IOException {
        List<EntityPart> parts = List.of(
                EntityPart.withName("message")
                        .content("from response")
                        .mediaType(MediaType.TEXT_PLAIN_TYPE)
                        .build());
        return Response.ok(parts).build();
    }

    public static class EchoBody {
        @RestForm
        @PartType(MediaType.TEXT_PLAIN)
        public String text;
    }
}
