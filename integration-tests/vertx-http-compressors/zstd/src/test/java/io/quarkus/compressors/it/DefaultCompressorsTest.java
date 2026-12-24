package io.quarkus.compressors.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.netty.handler.codec.compression.Zstd;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.http.HttpVersion;

@QuarkusTest
public class DefaultCompressorsTest extends AbstractCompressionTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "null", value = {
            "HTTP_1_1 | zstd      | null",
            "HTTP_1_1 | zstd,gzip | gzip",
            "HTTP_2   | zstd      | null",
            "HTTP_2   | zstd,gzip | gzip"
    })
    void zstdRemainsOptIn(HttpVersion version, String acceptEncoding, String contentEncoding) throws IOException {
        assertThat(Zstd.isAvailable()).as("zstd-jni is available to the application").isTrue();
        assertResponse(version, "/yes/text", acceptEncoding, contentEncoding);
    }
}
