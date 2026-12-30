package io.quarkus.it.kafka.zstd;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.github.luben.zstd.Zstd;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;

/**
 * When zstd-jni is there, and it comes with the Kafka client, Netty relies on it to decompress the requests having
 * {@code Content-Encoding: zstd}.
 */
@QuarkusTest
@QuarkusTestResource(KafkaTestResource.class)
public class ZstdHttpDecompressionTest {

    @ParameterizedTest(name = "request compressed at level {0}")
    @ValueSource(ints = { -5, 3, 19 })
    public void serverDecompressesRequest(int level) {
        assertThat(echo(Zstd.compress(Frames.PAYLOAD, level), "zstd")).isEqualTo(Frames.PAYLOAD);
    }

    @Test
    public void serverDecompressesStreamedRequest() {
        assertThat(echo(Frames.streamed(), "zstd")).isEqualTo(Frames.PAYLOAD);
    }

    @Test
    public void serverDecompressesConsecutiveFrames() {
        assertThat(echo(Frames.twice(Frames.streamed()), "zstd")).isEqualTo(Frames.twice(Frames.PAYLOAD));
    }

    @Test
    public void serverDecompressesLargeRequest() {
        // the compressed request is larger than the buffers of the HTTP server and of the decoder
        byte[] payload = Payloads.bytes(8_000_000, 7);
        byte[] compressed = Zstd.compress(payload, -7);
        assertThat(compressed.length).isBetween(500_000, payload.length);

        assertThat(echo(compressed, "zstd")).isEqualTo(payload);
    }

    @Test
    public void serverLeavesIdentityRequestAlone() {
        byte[] frame = Zstd.compress(Frames.PAYLOAD, 3);

        assertThat(echo(frame, "identity")).isEqualTo(frame);
    }

    private static byte[] echo(byte[] body, String contentEncoding) {
        return RestAssured.given()
                .contentType("application/octet-stream").header("Content-Encoding", contentEncoding).body(body)
                .post("/echo")
                .then().statusCode(200)
                .extract().asByteArray();
    }
}
