package org.jboss.resteasy.reactive.common.providers.serialisers;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Objects;

import org.junit.jupiter.api.Test;

class PathPartBodyHandlerTest {

    @Test
    void writesCountLargerThanIntegerMaxValue() throws IOException {
        assertEquals(3L << 30, write(3L << 30));
    }

    @Test
    void writesCountLargerThanFourGibibytes() throws IOException {
        assertEquals((4L << 30) + 100, write((4L << 30) + 100));
    }

    private static long write(long count) throws IOException {
        CountingOutputStream out = new CountingOutputStream();
        PathPartBodyHandler.doWrite(new EndlessInputStream(), 0, count, out);
        return out.count;
    }

    private static final class EndlessInputStream extends InputStream {

        @Override
        public int read() {
            return 0;
        }

        @Override
        public int read(byte[] b, int off, int len) {
            Objects.checkFromIndexSize(off, len, b.length);
            return len;
        }
    }

    private static final class CountingOutputStream extends OutputStream {

        private long count;

        @Override
        public void write(int b) {
            count++;
        }

        @Override
        public void write(byte[] b, int off, int len) {
            count += len;
        }
    }
}
