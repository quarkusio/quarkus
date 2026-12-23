package io.quarkus.vertx.http;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;
import io.smallrye.certs.Format;
import io.smallrye.certs.junit5.Certificate;
import io.smallrye.certs.junit5.Certificates;

/**
 * The redirection of an insecure request keeps the host of the {@code Host} header, also when it is an IPv6 literal.
 */
@Certificates(baseDir = "target/certs", certificates = @Certificate(name = "redirect-host-test", password = "secret", formats = {
        Format.PEM }))
class InsecureRequestsRedirectHostTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addAsResource(new File("target/certs/redirect-host-test.key"), "server-key.key")
                    .addAsResource(new File("target/certs/redirect-host-test.crt"), "server-cert.crt"))
            .overrideRuntimeConfigKey("quarkus.http.insecure-requests", "REDIRECT")
            .overrideRuntimeConfigKey("quarkus.http.ssl.certificate.files", "server-cert.crt")
            .overrideRuntimeConfigKey("quarkus.http.ssl.certificate.key-files", "server-key.key");

    @Test
    void hostName() {
        assertThat(location("localhost:8081")).isEqualTo("https://localhost:8444/path?a=b");
        assertThat(location("localhost")).isEqualTo("https://localhost:8444/path?a=b");
    }

    @Test
    void ipv4() {
        assertThat(location("127.0.0.1:8081")).isEqualTo("https://127.0.0.1:8444/path?a=b");
    }

    @Test
    void ipv6() {
        assertThat(location("[::1]:8081")).isEqualTo("https://[::1]:8444/path?a=b");
        assertThat(location("[::1]")).isEqualTo("https://[::1]:8444/path?a=b");
        assertThat(location("[2001:db8::1]:8081")).isEqualTo("https://[2001:db8::1]:8444/path?a=b");
    }

    private static String location(String host) {
        return RestAssured.given()
                .redirects().follow(false)
                .header("Host", host)
                .get("/path?a=b")
                .then()
                .statusCode(301)
                .extract().header("Location");
    }
}
