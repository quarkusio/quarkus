package org.jboss.resteasy.reactive.server.handlers;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;

import org.jboss.resteasy.reactive.common.util.StreamUtil;
import org.jboss.resteasy.reactive.server.core.ResteasyReactiveRequestContext;
import org.jboss.resteasy.reactive.server.spi.ServerHttpRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class InputHandlerTest {

    @Test
    void emptyBodyReturnsEmptyByteArrayInputStream() throws IOException {
        AtomicReference<InputStream> captured = new AtomicReference<>();
        InputHandler.InputListener listener = newListener(1024, mock(Executor.class), mock(ServerHttpRequest.class), captured);

        listener.data(ByteBuffer.allocate(0));
        listener.done();

        InputStream stream = captured.get();
        assertInstanceOf(ByteArrayInputStream.class, stream);
        assertTrue(StreamUtil.isEmpty(stream));
        assertEquals(0, stream.available());
        assertEquals(-1, stream.read());
    }

    @Test
    void singleHeapChunkReusesBackingArrayWithoutCopy() throws IOException {
        AtomicReference<InputStream> captured = new AtomicReference<>();
        InputHandler.InputListener listener = newListener(1024, mock(Executor.class), mock(ServerHttpRequest.class), captured);

        byte[] backing = "xxhelloxx".getBytes(UTF_8);
        ByteBuffer sliced = ByteBuffer.wrap(backing, 2, 5).slice();
        sliced.position(1); // "ello"
        listener.data(sliced);
        listener.done();

        InputStream stream = captured.get();
        assertInstanceOf(ByteArrayInputStream.class, stream);
        assertEquals(4, stream.available());
        assertTrue(stream.markSupported());
        // Mutating the backing array proves no defensive copy was made
        backing[3] = 'E';
        assertEquals("Ello", new String(stream.readAllBytes(), UTF_8));
        stream.reset();
        assertEquals("Ello", new String(stream.readAllBytes(), UTF_8));
    }

    @Test
    void singleDirectChunkReadsWithoutBackingArray() throws IOException {
        AtomicReference<InputStream> captured = new AtomicReference<>();
        InputHandler.InputListener listener = newListener(1024, mock(Executor.class), mock(ServerHttpRequest.class), captured);

        byte[] bytes = "direct-payload".getBytes(UTF_8);
        ByteBuffer direct = ByteBuffer.allocateDirect(bytes.length);
        direct.put(bytes).flip();
        listener.data(direct);
        listener.done();

        InputStream stream = captured.get();
        assertEquals(bytes.length, stream.available());
        assertTrue(stream.markSupported());
        assertArrayEquals(bytes, stream.readAllBytes());
        assertEquals(-1, stream.read());
        stream.reset();
        assertArrayEquals(bytes, stream.readAllBytes());
        assertEquals(0, direct.position());
        assertEquals(bytes.length, direct.limit());
    }

    @Test
    void multipleChunksSupportReadSkipMarkAndResetWithoutMutatingBuffers() throws IOException {
        AtomicReference<InputStream> captured = new AtomicReference<>();
        InputHandler.InputListener listener = newListener(1024, mock(Executor.class), mock(ServerHttpRequest.class), captured);

        ByteBuffer chunk1 = ByteBuffer.wrap(new byte[] { 'x', 0x00, 0x01, (byte) 0xFF });
        chunk1.position(1); // [0x00, 0x01, 0xFF]
        ByteBuffer empty = ByteBuffer.allocate(0);
        ByteBuffer chunk2 = ByteBuffer.allocateDirect(2);
        chunk2.put(new byte[] { 0x02, 0x03 }).flip();
        ByteBuffer chunk3 = ByteBuffer.wrap(new byte[] { 0x04, 0x05, 0x06 });

        listener.data(chunk1);
        listener.data(empty);
        listener.data(chunk2);
        listener.data(chunk3);
        listener.done();

        InputStream stream = captured.get();
        byte[] expected = new byte[] { 0x00, 0x01, (byte) 0xFF, 0x02, 0x03, 0x04, 0x05, 0x06 };

        assertEquals(expected.length, stream.available());
        assertEquals(0x00, stream.read());
        assertEquals(0x01, stream.read());
        assertEquals(0xFF, stream.read()); // unsigned

        stream.mark(100);
        byte[] dst = new byte[6];
        assertEquals(0, stream.read(dst, 0, 0));
        assertThrows(NullPointerException.class, () -> stream.read(null, 0, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> stream.read(dst, -1, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> stream.read(dst, 5, 2));

        assertEquals(4, stream.read(dst, 1, 4));
        assertArrayEquals(new byte[] { 0x00, 0x02, 0x03, 0x04, 0x05, 0x00 }, dst);
        assertEquals(1, stream.available());

        assertEquals(0, stream.skip(-5));
        assertEquals(0, stream.skip(0));
        assertEquals(1, stream.skip(Long.MAX_VALUE));
        assertEquals(0, stream.available());
        assertEquals(0, stream.read(dst, 0, 0));
        assertEquals(-1, stream.read(dst, 0, 1));
        assertEquals(-1, stream.read());

        stream.reset();
        assertEquals(5, stream.available());
        assertEquals(2, stream.skip(2));
        assertArrayEquals(new byte[] { 0x04, 0x05, 0x06 }, stream.readAllBytes());

        // Underlying ByteBuffers were never mutated
        assertEquals(1, chunk1.position());
        assertEquals(4, chunk1.limit());
        assertEquals(0, chunk2.position());
        assertEquals(2, chunk2.limit());
        assertEquals(0, chunk3.position());
        assertEquals(3, chunk3.limit());
    }

    @Test
    void singleChunkOverflowPassesOriginalBufferToWorker() {
        ServerHttpRequest request = mock(ServerHttpRequest.class);
        Executor worker = mock(Executor.class);
        AtomicReference<InputStream> captured = new AtomicReference<>();
        InputStream blockingStream = mock(InputStream.class);
        when(request.createInputStream(any(ByteBuffer.class))).thenReturn(blockingStream);

        InputHandler.InputListener listener = newListener(4, worker, request, captured);
        ByteBuffer oversized = ByteBuffer.wrap("12345".getBytes(UTF_8));
        listener.data(oversized);

        verify(request).pauseRequestInput();
        ArgumentCaptor<ByteBuffer> captor = ArgumentCaptor.forClass(ByteBuffer.class);
        verify(request).createInputStream(captor.capture());
        assertSame(oversized, captor.getValue());
        assertSame(blockingStream, captured.get());
        verify(listener.context).resume(worker);
    }

    @Test
    void multipleChunkOverflowCoalescesAndDelegatesToWorker() {
        ServerHttpRequest request = mock(ServerHttpRequest.class);
        Executor worker = mock(Executor.class);
        AtomicReference<InputStream> captured = new AtomicReference<>();
        InputStream blockingStream = mock(InputStream.class);
        when(request.createInputStream(any(ByteBuffer.class))).thenReturn(blockingStream);

        InputHandler.InputListener listener = newListener(4, worker, request, captured);
        listener.data(ByteBuffer.wrap("12".getBytes(UTF_8)));
        listener.data(ByteBuffer.wrap("345".getBytes(UTF_8)));

        verify(request).pauseRequestInput();
        ArgumentCaptor<ByteBuffer> captor = ArgumentCaptor.forClass(ByteBuffer.class);
        verify(request).createInputStream(captor.capture());
        byte[] actual = new byte[captor.getValue().remaining()];
        captor.getValue().get(actual);
        assertEquals("12345", new String(actual, UTF_8));
        assertSame(blockingStream, captured.get());
        verify(listener.context).resume(worker);
    }

    private static InputHandler.InputListener newListener(long maxBufferSize, Executor worker, ServerHttpRequest request,
            AtomicReference<InputStream> captured) {
        ResteasyReactiveRequestContext context = mock(ResteasyReactiveRequestContext.class);
        when(context.serverRequest()).thenReturn(request);
        when(context.setInputStream(any(InputStream.class))).thenAnswer(inv -> {
            captured.set(inv.getArgument(0));
            return context;
        });
        InputHandler handler = new InputHandler(maxBufferSize, () -> worker);
        return handler.new InputListener(context);
    }
}
