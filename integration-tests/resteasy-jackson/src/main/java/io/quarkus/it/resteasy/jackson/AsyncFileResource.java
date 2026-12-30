package io.quarkus.it.resteasy.jackson;

import java.nio.file.Files;
import java.util.concurrent.CompletionStage;

import jakarta.inject.Inject;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;

import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.file.AsyncFile;
import io.vertx.core.file.OpenOptions;

/**
 * Writes the request body to a temporary file with a Vert.x {@link AsyncFile} and reads it back.
 * <p>
 * {@link AsyncFile} is backed by {@link java.nio.channels.AsynchronousFileChannel}, which the native image
 * initializes at run time. On Windows this covers the I/O completion port of {@code sun.nio.ch.Iocp}.
 */
@Path("/async-file")
public class AsyncFileResource {

    @Inject
    Vertx vertx;

    @POST
    @Produces("text/plain")
    public CompletionStage<String> roundTrip(String body) throws Exception {
        String file = Files.createTempFile("quarkus-async-file", ".txt").toString();
        OpenOptions options = new OpenOptions().setRead(true).setWrite(true);
        return vertx.fileSystem().open(file, options)
                .compose(asyncFile -> asyncFile.write(Buffer.buffer(body))
                        .compose(v -> asyncFile.read(Buffer.buffer(), 0, 0, body.length()))
                        .compose(buffer -> asyncFile.close().map(buffer.toString())))
                .eventually(() -> vertx.fileSystem().delete(file))
                .toCompletionStage();
    }
}
