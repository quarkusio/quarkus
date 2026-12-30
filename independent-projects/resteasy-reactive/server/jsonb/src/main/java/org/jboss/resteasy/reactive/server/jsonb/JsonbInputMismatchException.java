package org.jboss.resteasy.reactive.server.jsonb;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

/**
 * Thrown when the JSON-B message body reader cannot bind the request body to the target type
 * because the JSON input does not match it (for example a JSON object is sent where a JSON
 * array is expected). The response defaults to {@code 400 Bad Request}, but the cause
 * (a {@code JsonbException}) may be used for exception mapper resolution so that user-provided
 * mappers can customize the response.
 */
public class JsonbInputMismatchException extends WebApplicationException {

    public JsonbInputMismatchException(Throwable cause) {
        super(cause, Response.Status.BAD_REQUEST);
    }
}
