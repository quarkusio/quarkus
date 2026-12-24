package org.jboss.resteasy.reactive.server.handlers;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

import jakarta.ws.rs.HttpMethod;

import org.jboss.resteasy.reactive.server.core.ResteasyReactiveRequestContext;
import org.jboss.resteasy.reactive.server.spi.ServerHttpRequest;
import org.jboss.resteasy.reactive.server.spi.ServerRestHandler;

/**
 * Handler that reads data and sets up the input stream.
 * <p>
 * By default this will attempt to buffer and use a fully in memory stream,
 * to allow the request to stay on the IO thread. If the request is too large
 * it will be delegated to an executor and a blocking stream used instead.
 */
public class InputHandler implements ServerRestHandler {

    private static final byte[] EMPTY_BYTES = new byte[0];

    final long maxBufferSize;
    private volatile Executor workerExecutor;
    private final Supplier<Executor> workerExecutorSupplier;
    private final ClassLoader originalTCCL;

    public InputHandler(long maxBufferSize, Supplier<Executor> workerExecutorSupplier) {
        this.maxBufferSize = maxBufferSize;
        this.workerExecutorSupplier = workerExecutorSupplier;
        // capture the proper TCCL in order to avoid losing it to Vert.x in dev-mode
        this.originalTCCL = Thread.currentThread().getContextClassLoader();

    }

    @Override
    public void handle(ResteasyReactiveRequestContext context) throws Exception {
        // in some cases, with sub-resource locators or via request filters,
        // it's possible we've already read the entity
        if (context.hasInputStream()) {
            // let's not set it twice
            return;
        }
        if (context.serverRequest().getRequestMethod().equals(HttpMethod.GET) ||
                context.serverRequest().getRequestMethod().equals(HttpMethod.HEAD)) {
            return;
        }
        InputListener h = new InputListener(context);
        context.suspend();
        ServerHttpRequest req = context.serverRequest();
        if (!req.isRequestEnded()) {
            req.setReadListener(h);
            req.resumeRequestInput();
        } else {
            req.resumeRequestInput();
            h.done();
        }
    }

    class InputListener implements ServerHttpRequest.ReadCallback {
        final ResteasyReactiveRequestContext context;
        int dataCount;
        ByteBuffer first;
        List<ByteBuffer> more;

        InputListener(ResteasyReactiveRequestContext context) {
            this.context = context;
        }

        @Override
        public void done() {
            context.setInputStream(toInputStream());
            Thread.currentThread().setContextClassLoader(originalTCCL);
            context.resume();
        }

        @Override
        public void data(ByteBuffer event) {
            int remaining = event.remaining();
            if (remaining == 0) {
                return;
            }
            dataCount += remaining;
            if (first == null) {
                first = event;
            } else {
                if (more == null) {
                    more = new ArrayList<>();
                }
                more.add(event);
            }
            if (dataCount > maxBufferSize) {
                context.serverRequest().pauseRequestInput();
                if (workerExecutor == null) {
                    workerExecutor = workerExecutorSupplier.get();
                }
                ByteBuffer initial = (more == null) ? first : ByteBuffer.wrap(coalesce());
                //todo timeout
                context.setInputStream(context.serverRequest().createInputStream(initial));
                context.resume(workerExecutor);
            }
        }

        private InputStream toInputStream() {
            if (dataCount == 0) {
                return new ByteArrayInputStream(EMPTY_BYTES);
            }
            if (more == null) {
                if (first.hasArray()) {
                    return new ByteArrayInputStream(first.array(), first.arrayOffset() + first.position(), first.remaining());
                }
                return new ByteBufferListInputStream(first, null, dataCount);
            }
            return new ByteBufferListInputStream(first, more, dataCount);
        }

        private byte[] coalesce() {
            byte[] ar = new byte[dataCount];
            int count = first.remaining();
            first.get(ar, 0, count);
            for (ByteBuffer i : more) {
                int remaining = i.remaining();
                i.get(ar, count, remaining);
                count += remaining;
            }
            return ar;
        }
    }

    /**
     * Read-only {@link InputStream} over one or more buffered {@link ByteBuffer} chunks without copying them into a
     * contiguous array. Does not mutate the underlying buffers' position or limit.
     */
    static final class ByteBufferListInputStream extends InputStream {
        private final ByteBuffer first;
        private final List<ByteBuffer> more;
        private int index = -1;
        private int pos;
        private int remaining;
        private int markedIndex = -1;
        private int markedPos;
        private int markedRemaining;

        ByteBufferListInputStream(ByteBuffer first, List<ByteBuffer> more, int remaining) {
            this.first = first;
            this.more = more;
            this.remaining = remaining;
            this.markedRemaining = remaining;
        }

        private ByteBuffer currentBuffer() {
            ByteBuffer buf = (index < 0) ? first : more.get(index);
            while (pos >= buf.remaining()) {
                if (more == null || index + 1 >= more.size()) {
                    return null;
                }
                index++;
                pos = 0;
                buf = more.get(index);
            }
            return buf;
        }

        @Override
        public int read() {
            if (remaining == 0) {
                return -1;
            }
            ByteBuffer buf = currentBuffer();
            if (buf == null) {
                return -1;
            }
            byte b = buf.get(buf.position() + pos);
            pos++;
            remaining--;
            return b & 0xFF;
        }

        @Override
        public int read(byte[] b, int off, int len) {
            Objects.checkFromIndexSize(off, len, b.length);
            if (len == 0) {
                return 0;
            }
            if (remaining == 0) {
                return -1;
            }
            int totalRead = 0;
            while (totalRead < len && remaining > 0) {
                ByteBuffer buf = currentBuffer();
                if (buf == null) {
                    break;
                }
                int toRead = Math.min(len - totalRead, buf.remaining() - pos);
                buf.get(buf.position() + pos, b, off + totalRead, toRead);
                pos += toRead;
                totalRead += toRead;
                remaining -= toRead;
            }
            return totalRead == 0 ? -1 : totalRead;
        }

        @Override
        public int available() {
            return remaining;
        }

        @Override
        public long skip(long n) {
            if (n <= 0 || remaining == 0) {
                return 0;
            }
            long toSkip = Math.min(n, remaining);
            long skipped = 0;
            while (skipped < toSkip) {
                ByteBuffer buf = currentBuffer();
                if (buf == null) {
                    break;
                }
                int step = (int) Math.min(toSkip - skipped, buf.remaining() - pos);
                pos += step;
                skipped += step;
                remaining -= step;
            }
            return skipped;
        }

        @Override
        public boolean markSupported() {
            return true;
        }

        @Override
        public void mark(int readlimit) {
            markedIndex = index;
            markedPos = pos;
            markedRemaining = remaining;
        }

        @Override
        public void reset() {
            index = markedIndex;
            pos = markedPos;
            remaining = markedRemaining;
        }
    }
}
