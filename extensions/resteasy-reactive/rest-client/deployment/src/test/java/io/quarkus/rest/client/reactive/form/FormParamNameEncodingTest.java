package io.quarkus.rest.client.reactive.form;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Form;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;

import org.jboss.resteasy.reactive.RestForm;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.rest.client.reactive.QuarkusRestClientBuilder;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;

public class FormParamNameEncodingTest {

    private static final String EXPECTED = "100%=3|a+b=1|x&y=2";

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar.addClasses(Resource.class, Client.class));

    @TestHTTPResource
    URI baseUri;

    @Test
    void formParams() {
        assertThat(client().params("1", "2", "3")).isEqualTo(EXPECTED);
    }

    @Test
    void formMap() {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("a+b", "1");
        form.put("x&y", "2");
        form.put("100%", "3");
        assertThat(client().map(form)).isEqualTo(EXPECTED);
    }

    @Test
    void multivaluedMapEntity() {
        MultivaluedMap<String, String> form = new MultivaluedHashMap<>();
        form.add("a+b", "1");
        form.add("x&y", "2");
        form.add("100%", "3");
        assertThat(client().multivaluedMap(form)).isEqualTo(EXPECTED);
    }

    @Test
    void formEntity() {
        Form form = new Form().param("a+b", "1").param("x&y", "2").param("100%", "3");
        assertThat(client().form(form)).isEqualTo(EXPECTED);
    }

    private Client client() {
        return QuarkusRestClientBuilder.newBuilder().baseUri(baseUri).build(Client.class);
    }

    @Path("/names")
    public interface Client {
        @POST
        String params(@FormParam("a+b") String first, @RestForm("x&y") String second, @RestForm("100%") String third);

        @POST
        String map(@RestForm Map<String, String> form);

        @POST
        @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
        String multivaluedMap(MultivaluedMap<String, String> form);

        @POST
        @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
        String form(Form form);
    }

    @Path("/names")
    public static class Resource {

        @POST
        @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
        public String names(MultivaluedMap<String, String> all) {
            List<String> fields = new ArrayList<>();
            for (Map.Entry<String, List<String>> entry : all.entrySet()) {
                fields.add(entry.getKey() + "=" + String.join(",", entry.getValue()));
            }
            Collections.sort(fields);
            return String.join("|", fields);
        }
    }
}
