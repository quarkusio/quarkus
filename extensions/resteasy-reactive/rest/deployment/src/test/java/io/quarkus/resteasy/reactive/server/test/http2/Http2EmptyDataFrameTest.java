package io.quarkus.resteasy.reactive.server.test.http2;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.smallrye.common.annotation.Blocking;
import io.smallrye.mutiny.Uni;

/**
 * HTTP/2 allows an empty DATA frame without END_STREAM in the middle of a request body. It must not end the body.
 */
public class Http2EmptyDataFrameTest {

    private static final byte[] PREFACE = "PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n".getBytes(StandardCharsets.US_ASCII);
    private static final int STREAM_ID = 1;

    private static final int TYPE_DATA = 0x0;
    private static final int TYPE_HEADERS = 0x1;
    private static final int TYPE_RST_STREAM = 0x3;
    private static final int TYPE_SETTINGS = 0x4;
    private static final int TYPE_GOAWAY = 0x7;

    private static final int FLAG_END_STREAM = 0x1;
    private static final int FLAG_ACK = 0x1;
    private static final int FLAG_END_HEADERS = 0x4;

    @RegisterExtension
    static final QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(EchoResource.class));

    @TestHTTPResource("/echo/blocking")
    URL blockingUrl;

    @TestHTTPResource("/echo/uni")
    URL uniUrl;

    @Test
    public void blockingEndpointReadsWholeBody() throws IOException {
        String response = postWithEmptyDataFrame(blockingUrl, "AAA", "BBB");
        assertThat(response).isEqualTo("6");
    }

    @Test
    public void uniEndpointReadsWholeBodyAboveBufferSize() throws IOException {
        // above the default quarkus.rest.input-buffer-size (10k), so the rest of the body is read through VertxInputStream
        String response = postWithEmptyDataFrame(uniUrl, "A".repeat(12_000), "B".repeat(3_000));
        assertThat(response).isEqualTo("15000");
    }

    /**
     * Sends a POST over h2c (prior knowledge) on a raw socket, as the frames are:
     * HEADERS, DATA(part1), DATA(empty, no END_STREAM), DATA(part2, END_STREAM).
     * A raw socket is needed because Netty's HTTP/2 encoder drops empty non-terminal DATA frames.
     *
     * @return the response body
     */
    private static String postWithEmptyDataFrame(URL url, String part1, String part2) throws IOException {
        try (Socket socket = new Socket(url.getHost(), url.getPort())) {
            socket.setSoTimeout(10_000);
            OutputStream out = socket.getOutputStream();
            DataInputStream in = new DataInputStream(socket.getInputStream());

            out.write(PREFACE);
            writeFrame(out, TYPE_SETTINGS, 0, 0, new byte[0]);
            writeFrame(out, TYPE_HEADERS, FLAG_END_HEADERS, STREAM_ID, requestHeaders(url));
            writeFrame(out, TYPE_DATA, 0, STREAM_ID, part1.getBytes(StandardCharsets.US_ASCII));
            writeFrame(out, TYPE_DATA, 0, STREAM_ID, new byte[0]);
            writeFrame(out, TYPE_DATA, FLAG_END_STREAM, STREAM_ID, part2.getBytes(StandardCharsets.US_ASCII));
            out.flush();

            StringBuilder body = new StringBuilder();
            while (true) {
                // frame header: length (24 bits), type, flags, stream id (31 bits)
                int length = (in.readUnsignedByte() << 16) | in.readUnsignedShort();
                int type = in.readUnsignedByte();
                int flags = in.readUnsignedByte();
                int streamId = in.readInt() & 0x7fffffff;
                byte[] payload = in.readNBytes(length);

                if (type == TYPE_SETTINGS && (flags & FLAG_ACK) == 0) {
                    writeFrame(out, TYPE_SETTINGS, FLAG_ACK, 0, new byte[0]);
                } else if (type == TYPE_DATA && streamId == STREAM_ID) {
                    body.append(new String(payload, StandardCharsets.US_ASCII));
                } else if (type == TYPE_RST_STREAM || type == TYPE_GOAWAY) {
                    throw new IOException("Server ended the exchange with frame type " + type);
                }
                if (streamId == STREAM_ID && (type == TYPE_DATA || type == TYPE_HEADERS)
                        && (flags & FLAG_END_STREAM) != 0) {
                    return body.toString();
                }
            }
        }
    }

    private static void writeFrame(OutputStream out, int type, int flags, int streamId, byte[] payload)
            throws IOException {
        byte[] frame = new byte[9 + payload.length];
        frame[0] = (byte) (payload.length >> 16);
        frame[1] = (byte) (payload.length >> 8);
        frame[2] = (byte) payload.length;
        frame[3] = (byte) type;
        frame[4] = (byte) flags;
        frame[5] = (byte) (streamId >> 24);
        frame[6] = (byte) (streamId >> 16);
        frame[7] = (byte) (streamId >> 8);
        frame[8] = (byte) streamId;
        System.arraycopy(payload, 0, frame, 9, payload.length);
        out.write(frame);
    }

    /**
     * HPACK header block, using only indexed fields and literals without indexing (no Huffman encoding).
     */
    private static byte[] requestHeaders(URL url) {
        ByteArrayOutputStream block = new ByteArrayOutputStream();
        block.write(0x83); // :method POST, static table index 3
        block.write(0x86); // :scheme http, static table index 6
        literalHeader(block, ":path", url.getPath());
        literalHeader(block, ":authority", url.getHost() + ":" + url.getPort());
        literalHeader(block, "content-type", "text/plain");
        return block.toByteArray();
    }

    private static void literalHeader(ByteArrayOutputStream block, String name, String value) {
        block.write(0x00); // literal header field without indexing, new name
        block.write(name.length());
        block.writeBytes(name.getBytes(StandardCharsets.US_ASCII));
        block.write(value.length());
        block.writeBytes(value.getBytes(StandardCharsets.US_ASCII));
    }

    @Path("/echo")
    public static class EchoResource {

        @POST
        @Path("blocking")
        @Blocking
        public String blocking(String body) {
            return String.valueOf(body.length());
        }

        @POST
        @Path("uni")
        public Uni<String> uni(String body) {
            return Uni.createFrom().item(String.valueOf(body.length()));
        }
    }
}
