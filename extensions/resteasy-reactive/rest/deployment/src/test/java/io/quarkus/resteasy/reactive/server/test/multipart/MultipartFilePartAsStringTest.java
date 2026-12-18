package io.quarkus.resteasy.reactive.server.test.multipart;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestForm;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * A file part bound to a {@code @RestForm String} parameter does not leave the uploaded file open.
 */
@EnabledOnOs(OS.LINUX)
public class MultipartFilePartAsStringTest {

    private static final String UPLOADS_DIRECTORY_NAME = "multipart-file-part-as-string-uploads";

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(Resource.class))
            .overrideRuntimeConfigKey("quarkus.http.body.uploads-directory", "target/" + UPLOADS_DIRECTORY_NAME);

    @Test
    void filePartReadAsStringIsClosed() throws IOException {
        long before = openUploadHandles();
        for (int i = 0; i < 50; i++) {
            String body = given().multiPart("text", "notes.txt", "hello".getBytes(StandardCharsets.UTF_8), "text/plain")
                    .post("/file-part-as-string")
                    .then().statusCode(200)
                    .extract().asString();
            assertThat(body).isEqualTo("hello");
        }
        assertThat(openUploadHandles() - before).as("open handles on uploaded files").isZero();
    }

    private static long openUploadHandles() throws IOException {
        try (Stream<Path> fds = Files.list(Path.of("/proc/self/fd"))) {
            return fds.map(fd -> {
                try {
                    return Files.readSymbolicLink(fd).toString();
                } catch (IOException e) {
                    return "";
                }
            }).filter(target -> target.contains(UPLOADS_DIRECTORY_NAME)).count();
        }
    }

    @jakarta.ws.rs.Path("/file-part-as-string")
    public static class Resource {

        @POST
        @Consumes(MediaType.MULTIPART_FORM_DATA)
        public String upload(@RestForm String text) {
            return text;
        }
    }
}
