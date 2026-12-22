package io.quarkus.compressors.it;

import static io.quarkus.compressors.it.CompressedResource.TEXT;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.zip.GZIPInputStream;

import jakarta.inject.Inject;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import com.github.luben.zstd.ZstdInputStream;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.http.HttpVersion;
import io.vertx.ext.web.client.WebClientOptions;
import io.vertx.mutiny.core.Vertx;
import io.vertx.mutiny.ext.web.client.WebClient;

@QuarkusTest
public class ZstdCompressionTest {

    @Inject
    Vertx vertx;

    @TestHTTPResource("/compressed")
    String url;

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "null", value = {
            "HTTP_1_1 | zstd                     | zstd",
            "HTTP_1_1 | gzip                     | gzip",
            "HTTP_1_1 | zstd;q=1.0, gzip;q=0.5   | zstd",
            "HTTP_1_1 | zstd;q=0.5, gzip;q=1.0   | gzip",
            "HTTP_1_1 | gzip,zstd                | zstd",
            "HTTP_1_1 | zstd;q=0, gzip           | gzip",
            "HTTP_1_1 | null                     | null",
            "HTTP_2   | zstd                     | zstd",
            "HTTP_2   | gzip                     | gzip",
            "HTTP_2   | zstd;q=1.0, gzip;q=0.5   | zstd",
            "HTTP_2   | zstd;q=0.5, gzip;q=1.0   | gzip",
            "HTTP_2   | gzip,zstd                | zstd",
            "HTTP_2   | zstd;q=0, gzip           | gzip",
            "HTTP_2   | null                     | null"
    })
    void negotiatesCompression(HttpVersion version, String acceptEncoding, String contentEncoding) throws IOException {
        assertResponse(version, "/yes/text", acceptEncoding, contentEncoding);
    }

    @ParameterizedTest
    @EnumSource(value = HttpVersion.class, names = { "HTTP_1_1", "HTTP_2" })
    void respectsUncompressedEndpoint(HttpVersion version) throws IOException {
        assertResponse(version, "/no/text", "zstd,gzip", null);
    }

    private void assertResponse(HttpVersion version, String endpoint, String acceptEncoding, String contentEncoding)
            throws IOException {
        WebClient client = WebClient.create(vertx, new WebClientOptions()
                .setProtocolVersion(version)
                .setHttp2ClearTextUpgrade(version == HttpVersion.HTTP_2)
                .setDecompressionSupported(false));
        try {
            var request = client.getAbs(url + endpoint);
            if (acceptEncoding != null) {
                request.putHeader("Accept-Encoding", acceptEncoding);
            }
            var response = request.send().await().atMost(Duration.ofSeconds(10));

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.version()).isEqualTo(version);
            assertThat(response.getHeader("Content-Encoding")).isEqualTo(contentEncoding);

            byte[] body = response.body().getBytes();
            byte[] expected = TEXT.getBytes(UTF_8);
            if (contentEncoding != null) {
                assertThat(body.length).isLessThan(expected.length);
            }
            assertThat(decompress(contentEncoding, body)).isEqualTo(expected);
        } finally {
            client.close();
        }
    }

    private static byte[] decompress(String encoding, byte[] body) throws IOException {
        if (encoding == null) {
            return body;
        }
        try (InputStream input = new ByteArrayInputStream(body);
                InputStream decoder = switch (encoding) {
                    case "zstd" -> new ZstdInputStream(input);
                    case "gzip" -> new GZIPInputStream(input);
                    default -> throw new IllegalArgumentException("Unexpected encoding: " + encoding);
                }) {
            return decoder.readAllBytes();
        }
    }
}
