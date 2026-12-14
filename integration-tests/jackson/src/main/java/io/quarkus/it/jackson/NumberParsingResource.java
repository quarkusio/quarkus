package io.quarkus.it.jackson;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import tools.jackson.databind.ObjectMapper;

@Path("/number-parsing")
@Consumes(MediaType.TEXT_PLAIN)
@Produces(MediaType.TEXT_PLAIN)
public class NumberParsingResource {
    @Inject
    ObjectMapper mapper;

    @POST
    public String parse(String body) {
        try (var parser = mapper.tokenStreamFactory().createParser(body)) {
            parser.nextToken(); // start array
            StringBuilder result = new StringBuilder();
            for (int i = 0; i < 3; i++) {
                parser.nextToken();
                result.append(Long.toHexString(Double.doubleToRawLongBits(parser.getDoubleValue()))).append(':');
            }
            parser.nextToken();
            return result.append(parser.getDecimalValue()).toString();
        }
    }
}
