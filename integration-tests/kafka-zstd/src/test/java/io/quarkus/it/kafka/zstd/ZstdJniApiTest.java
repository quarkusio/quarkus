package io.quarkus.it.kafka.zstd;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;

/**
 * zstd-jni loads a native library and, depending on the version of Java, binds it with JNI or with the foreign function
 * API: these tests check that it works in a Quarkus application, with the calls made by the libraries relying on it.
 */
@QuarkusTest
@QuarkusTestResource(KafkaTestResource.class)
public class ZstdJniApiTest {

    private static final byte[] MAGIC = { (byte) 0x28, (byte) 0xB5, (byte) 0x2F, (byte) 0xFD };

    /**
     * The other tests exercise a different binding of the native library depending on the version of Java running them:
     * make sure it is the expected one, so that the multi-release jar is known to be honored by the class loaders.
     */
    @Test
    public void bindingMatchesJavaVersion() {
        String expected = Runtime.version().feature() >= 22 ? "ffm" : "jni";

        assertThat(RestAssured.get("/zstd/binding").then().statusCode(200).extract().asString()).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} compresses {2} bytes at level {1}")
    @CsvSource({
            "kafka,3,0", "kafka,3,1", "kafka,3,100000", "kafka,-3,100000", "kafka,19,100000", "kafka,3,3000000",
            "netty,3,0", "netty,3,1", "netty,3,100000", "netty,-3,100000", "netty,19,100000", "netty,3,3000000",
            "mongodb,3,0", "mongodb,3,1", "mongodb,3,100000", "mongodb,-3,100000", "mongodb,19,100000", "mongodb,3,3000000",
            "httpclient5,3,0", "httpclient5,3,1", "httpclient5,3,100000", "httpclient5,-3,100000", "httpclient5,19,100000",
            "httpclient5,3,3000000"
    })
    public void everyApiReadsWhatAnApiWrote(String api, int level, int size) {
        byte[] payload = Payloads.bytes(size, size);

        byte[] compressed = RestAssured.given()
                .contentType("application/octet-stream").body(payload).queryParam("level", level)
                .post("/zstd/compress/{api}", api)
                .then().statusCode(200)
                .extract().asByteArray();

        assertThat(compressed).startsWith(MAGIC);
        if (size > 1) {
            assertThat(compressed.length).isLessThan(size);
        }
        // the frames written as a stream do not declare the size of their content, which the MongoDB driver relies on
        boolean streamed = api.equals("kafka") || api.equals("httpclient5");
        String[] readers = streamed ? new String[] { "kafka", "netty", "httpclient5" }
                : new String[] { "kafka", "netty", "mongodb", "httpclient5" };
        for (String reader : readers) {
            assertThat(decompress(reader, compressed)).as("%s reads what %s wrote", reader, api).isEqualTo(payload);
        }
    }

    @ParameterizedTest(name = "{0} reads two frames, one after the other")
    @ValueSource(strings = { "kafka", "netty", "httpclient5" })
    public void consecutiveFramesAreRead(String api) {
        assertThat(decompress(api, Frames.twice(Frames.streamed()))).isEqualTo(Frames.twice(Frames.PAYLOAD));
    }

    @ParameterizedTest(name = "{0} rejects a corrupted frame")
    @ValueSource(strings = { "kafka", "netty", "httpclient5" })
    public void corruptedFrameIsRejected(String api) {
        // the frame ends with a checksum
        byte[] corrupted = Frames.streamed();
        corrupted[corrupted.length / 2] ^= 0x55;

        RestAssured.given()
                .contentType("application/octet-stream").body(corrupted)
                .post("/zstd/decompress/{api}", api)
                .then().statusCode(500);
    }

    private static byte[] decompress(String api, byte[] compressed) {
        return RestAssured.given()
                .contentType("application/octet-stream").body(compressed)
                .post("/zstd/decompress/{api}", api)
                .then().statusCode(200)
                .extract().asByteArray();
    }
}
