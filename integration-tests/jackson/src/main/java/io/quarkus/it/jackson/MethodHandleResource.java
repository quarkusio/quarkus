package io.quarkus.it.jackson;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.util.List;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import io.quarkus.runtime.annotations.RegisterForReflection;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.ObjectMapper;

@Path("/method-handle")
public class MethodHandleResource {

    private final ObjectMapper objectMapper;

    public MethodHandleResource(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public String reflect(String json) throws IOException {
        MethodHandlePojo pojo = objectMapper.readValue(json, MethodHandlePojo.class);
        return objectMapper.writeValueAsString(pojo);
    }

    @POST
    @Path("/constructor")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public String reflectConstructor(String json) {
        return objectMapper.writeValueAsString(objectMapper.readValue(json, ConstructorPojo.class));
    }

    @POST
    @Path("/getter-exception")
    @Produces(MediaType.TEXT_PLAIN)
    public String getterException() {
        try {
            objectMapper.writeValueAsString(new ThrowingPojo());
            throw new AssertionError("Expected the getter to throw");
        } catch (DatabindException e) {
            return e.getCause().getClass().getName() + ": " + e.getCause().getMessage();
        }
    }

    @POST
    @Path("/setter-exception")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.TEXT_PLAIN)
    public String setterException(String json) {
        try {
            objectMapper.readValue(json, ThrowingPojo.class);
            throw new AssertionError("Expected the setter to throw");
        } catch (DatabindException e) {
            return e.getCause().getClass().getName() + ": " + e.getCause().getMessage();
        }
    }

    @RegisterForReflection
    public static class ConstructorPojo {
        @JsonProperty
        private final String value;

        @JsonProperty
        private final List<String> invocationStackTrace;

        @JsonCreator
        public ConstructorPojo(@JsonProperty("value") String value) {
            this.value = value;
            invocationStackTrace = MethodHandlePojo.invocationStackTrace();
        }
    }

    @RegisterForReflection
    public static class ThrowingPojo {
        public String getValue() throws InvocationTargetException {
            throw new InvocationTargetException(null, "getter failure");
        }

        public void setValue(String value) throws InvocationTargetException {
            throw new InvocationTargetException(new IOException("setter failure"));
        }
    }
}
