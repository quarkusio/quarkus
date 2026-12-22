package io.quarkus.compressors.it;

import java.io.IOException;
import java.util.Map;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.vertx.core.http.HttpVersion;

@QuarkusTest
@TestProfile(ZstdCompressionTest.ZstdProfile.class)
public class ZstdCompressionTest extends AbstractCompressionTest {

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

    public static class ZstdProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.http.compressors", "zstd,gzip");
        }
    }
}
