package io.quarkus.rest.client.reactive.subresource;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.RestClientBuilder;
import org.jboss.resteasy.reactive.RestForm;
import org.jboss.resteasy.reactive.multipart.FileUpload;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;

public class SubResourceFormParamTest {

    @TestHTTPResource
    URI baseUri;

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar.addClasses(RootClient.class, SubClient.class, Resource.class));

    @Test
    void shouldSendSubResourceMethodFormParamsAsMultipart() throws IOException {
        RootClient client = RestClientBuilder.newBuilder().baseUri(baseUri).build(RootClient.class);

        assertThat(client.sub().upload("text", createFile())).isEqualTo("null|text|upload.txt:content");
    }

    @Test
    void shouldSendSubResourceLocatorFormParamAsMultipart() throws IOException {
        RootClient client = RestClientBuilder.newBuilder().baseUri(baseUri).build(RootClient.class);

        assertThat(client.subWithOwner("owner").upload("text", createFile())).isEqualTo("owner|text|upload.txt:content");
    }

    @Test
    void shouldSendSubResourceMethodFormParamsUrlEncoded() {
        RootClient client = RestClientBuilder.newBuilder().baseUri(baseUri).build(RootClient.class);

        assertThat(client.subWithOwner("owner").post(42, null)).isEqualTo("owner|42|null");
    }

    private static File createFile() throws IOException {
        File file = File.createTempFile("upload", ".txt");
        file.deleteOnExit();
        Files.writeString(file.toPath(), "content", StandardCharsets.UTF_8);
        return file;
    }

    @Path("/")
    public static class Resource {
        @POST
        @Path("upload")
        @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
        public String post(@RestForm String owner, @RestForm Integer number, @RestForm String missing) {
            return owner + "|" + number + "|" + missing;
        }

        @POST
        @Path("upload")
        @Consumes(MediaType.MULTIPART_FORM_DATA)
        public String upload(@RestForm String owner, @RestForm String text, @RestForm FileUpload file)
                throws IOException {
            return owner + "|" + text + "|" + file.fileName().replaceAll("upload.*\\.txt", "upload.txt") + ":"
                    + Files.readString(file.uploadedFile(), StandardCharsets.UTF_8);
        }
    }

    @Path("/")
    public interface RootClient {
        @Path("upload")
        SubClient sub();

        @Path("upload")
        SubClient subWithOwner(@RestForm("owner") String owner);
    }

    public interface SubClient {
        @POST
        @Consumes(MediaType.MULTIPART_FORM_DATA)
        String upload(@RestForm("text") String text, @RestForm("file") File file);

        @POST
        @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
        String post(@RestForm("number") Integer number, @RestForm("missing") String missing);
    }
}
