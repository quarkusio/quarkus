package io.quarkus.resteasy.reactive.jsonb.deployment.test.sse;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import jakarta.ws.rs.sse.InboundSseEvent;
import jakarta.ws.rs.sse.SseEvent;

import org.jboss.resteasy.reactive.client.impl.InboundSseEventImpl;
import org.jboss.resteasy.reactive.client.impl.SseEventSourceImpl;
import org.jboss.resteasy.reactive.client.impl.SseParser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.vertx.core.buffer.Buffer;

public class SseParserTest {

    @Test
    public void testParser() {
        // various EOF combinations
        testParser("data:foo\r\n\r\n", "foo", null, null, null, SseEvent.RECONNECT_NOT_SET);
        testParser("data:foo\n\n", "foo", null, null, null, SseEvent.RECONNECT_NOT_SET);
        testParser("data:foo\r\r", "foo", null, null, null, SseEvent.RECONNECT_NOT_SET);
        // split data line, with various EOF combinations
        testParser("data:foo\ndata:bar\n\n", "foo\nbar", null, null, null, SseEvent.RECONNECT_NOT_SET);
        testParser("data:foo\r\ndata:bar\r\n\r\n", "foo\nbar", null, null, null, SseEvent.RECONNECT_NOT_SET);
        testParser("data:foo\rdata:bar\r\r", "foo\nbar", null, null, null, SseEvent.RECONNECT_NOT_SET);
        // split data line with empty data in the middle
        testParser("data:foo\ndata\ndata:bar\n\n", "foo\n\nbar", null, null, null, SseEvent.RECONNECT_NOT_SET);
        testParser("data:foo\ndata:\ndata:bar\n\n", "foo\n\nbar", null, null, null, SseEvent.RECONNECT_NOT_SET);
        // empty data lines at the start and at the end
        testParser("data:\ndata:foo\n\n", "\nfoo", null, null, null, SseEvent.RECONNECT_NOT_SET);
        testParser("data\ndata:foo\n\n", "\nfoo", null, null, null, SseEvent.RECONNECT_NOT_SET);
        testParser("data:\ndata:\ndata:foo\n\n", "\n\nfoo", null, null, null, SseEvent.RECONNECT_NOT_SET);
        testParser("data:\ndata:\n\n", "\n", null, null, null, SseEvent.RECONNECT_NOT_SET);
        testParser("data:foo\ndata:\n\n", "foo\n", null, null, null, SseEvent.RECONNECT_NOT_SET);

        // no data: no event
        testParser("\n", "", null, null, null, SseEvent.RECONNECT_NOT_SET);
        testParser("data:\n\n", "", null, null, null, SseEvent.RECONNECT_NOT_SET);
        testParser("data\n\n", "", null, null, null, SseEvent.RECONNECT_NOT_SET);

        // all fields
        testParser("data:DATA\nid:ID\n:COMMENT\nretry:23\nevent:NAME\n\n", "DATA", "COMMENT", "ID", "NAME", 23);
        // all fields and no data
        testParser("id:ID\n:COMMENT\nretry:23\nevent:NAME\n\n", "", "COMMENT", "ID", "NAME", 23);

        // optional space after colon
        testParser("data:foo\n\n", "foo", null, null, null, SseEvent.RECONNECT_NOT_SET);
        testParser("data: foo\n\n", "foo", null, null, null, SseEvent.RECONNECT_NOT_SET);
        testParser("data:  foo\n\n", " foo", null, null, null, SseEvent.RECONNECT_NOT_SET);

        // UTF-8
        testParser("data: a¢€𐍈\n\n", "a¢€𐍈", null, null, null, SseEvent.RECONNECT_NOT_SET);

        // invalid retry is ignored
        testParser("data:DATA\nretry:-23\n\n", "DATA", null, null, null, SseEvent.RECONNECT_NOT_SET);
        testParser("data:DATA\nretry:ASD\n\n", "DATA", null, null, null, SseEvent.RECONNECT_NOT_SET);

        // two events
        testParser(Collections.singletonList("data:foo\n\ndata:bar\n\n"),
                Arrays.asList(new InboundSseEventImpl(null, null)
                        .setData("foo"),
                        new InboundSseEventImpl(null, null)
                                .setData("bar")));
        // two events with data
        testParser(Collections.singletonList("data:DATA\nid:ID\n:COMMENT\nretry:23\nevent:NAME\n\n"
                + "data:DATA2\nid:ID2\n:COMMENT2\nretry:232\nevent:NAME2\n\n"),
                Arrays.asList(new InboundSseEventImpl(null, null)
                        .setData("DATA")
                        .setId("ID")
                        .setComment("COMMENT")
                        .setReconnectDelay(23)
                        .setName("NAME"),
                        new InboundSseEventImpl(null, null)
                                .setData("DATA2")
                                .setId("ID2")
                                .setComment("COMMENT2")
                                .setReconnectDelay(232)
                                .setName("NAME2")));
        // two events with data, only ID is persistent
        testParser(Collections.singletonList("data:DATA\nid:ID\n:COMMENT\nretry:23\nevent:NAME\n\n"
                + "data:DATA2\n\n"),
                Arrays.asList(new InboundSseEventImpl(null, null)
                        .setData("DATA")
                        .setId("ID")
                        .setComment("COMMENT")
                        .setReconnectDelay(23)
                        .setName("NAME"),
                        new InboundSseEventImpl(null, null)
                                .setData("DATA2")
                                .setId("ID")));

        // two events in two buffers
        testParser(Arrays.asList("data:foo\n\n", "data:bar\n\n"),
                Arrays.asList(new InboundSseEventImpl(null, null)
                        .setData("foo"),
                        new InboundSseEventImpl(null, null)
                                .setData("bar")));
        // two events in two buffers at awkward places
        testParser(Arrays.asList("data:foo\n\ndata:b", "ar\n\n"),
                Arrays.asList(new InboundSseEventImpl(null, null)
                        .setData("foo"),
                        new InboundSseEventImpl(null, null)
                                .setData("bar")));
        // one event in two buffers
        testParser(Arrays.asList("data:f", "oo\n\n"),
                Collections.singletonList(new InboundSseEventImpl(null, null)
                        .setData("foo")));
        testParser(Arrays.asList("dat", "a:foo\n\n"),
                Collections.singletonList(new InboundSseEventImpl(null, null)
                        .setData("foo")));
        testParser(Arrays.asList("data", ":foo\n\n"),
                Collections.singletonList(new InboundSseEventImpl(null, null)
                        .setData("foo")));
        testParser(Arrays.asList("data:", "foo\n\n"),
                Collections.singletonList(new InboundSseEventImpl(null, null)
                        .setData("foo")));
        // chunk at the worst possible place, make sure we don't drop events
        testParser(Arrays.asList("data:\n", "data:foo\n\n"),
                Collections.singletonList(new InboundSseEventImpl(null, null)
                        .setData("\nfoo")));
        testParser(Arrays.asList("data:foo\n", "\n"),
                Collections.singletonList(new InboundSseEventImpl(null, null)
                        .setData("foo")));
        testParser(Arrays.asList("data:foo\n", "data:bar\n", "\n"),
                Collections.singletonList(new InboundSseEventImpl(null, null)
                        .setData("foo\nbar")));
        // one event in two buffers within a UTF-8 char
        testParserWithBytes(
                Arrays.asList(new byte[] { 'd', 'a', 't', 'a', ':', (byte) 0b11000010 },
                        new byte[] { (byte) 0b10100010, '\n', '\n' }),
                Collections.singletonList(new InboundSseEventImpl(null, null)
                        .setData("¢")));

        // BOM
        testParserWithBytes(
                Collections.singletonList(
                        new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'd', 'a', 't', 'a', ':', 'f', 'o', 'o', '\n',
                                '\n' }),
                Collections.singletonList(new InboundSseEventImpl(null, null)
                        .setData("foo")));

        // BOM not at the start of the stream: it is not skipped, and the BOM bytes are decoded as the
        // (invisible) U+FEFF character, which is a valid name char. It ends up at the start of the field name,
        // so the field is not "data" but U+FEFF followed by "data", an unknown field that is ignored.
        // As a result, we get a second event with empty data instead of "foo".
        testParserWithBytes(
                Arrays.asList(new byte[] { 'd', 'a', 't', 'a', ':', 'f', 'o', 'o', '\n', '\n' },
                        new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'd', 'a', 't', 'a', ':', 'f', 'o', 'o',
                                '\n', '\n' }),
                Arrays.asList(new InboundSseEventImpl(null, null)
                        .setData("foo"),
                        new InboundSseEventImpl(null, null)
                                .setData("")));
        // only the first BOM is skipped, even if it fills a whole buffer
        testParserWithBytes(
                Arrays.asList(new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF },
                        "\uFEFFevent:greet\ndata:ok\n\n".getBytes(StandardCharsets.UTF_8)),
                Collections.singletonList(new InboundSseEventImpl(null, null)
                        .setData("ok")));
        // BOM split across buffers
        byte[] bomEvent = "\uFEFFevent:greet\ndata:ok\n\n".getBytes(StandardCharsets.UTF_8);
        InboundSseEvent greet = new InboundSseEventImpl(null, null)
                .setName("greet")
                .setData("ok");
        for (int split = 1; split < 3; split++) {
            testParserWithBytes(
                    Arrays.asList(Arrays.copyOfRange(bomEvent, 0, split),
                            Arrays.copyOfRange(bomEvent, split, bomEvent.length)),
                    Collections.singletonList(greet));
        }
        // a new response can start with a BOM again
        testReset("\uFEFFevent:greet\ndata:ok\n\n", "\uFEFFevent:greet\ndata:ok\n\n", Arrays.asList(greet, greet));
        // and drops the incomplete event of the previous one
        testReset("event:stale\ndata:par", "\uFEFFevent:greet\ndata:ok\n\n", Collections.singletonList(greet));
        // invalid UTF-8
        Assertions.assertThrows(IllegalStateException.class,
                () -> testParserWithBytes(
                        Collections.singletonList(
                                new byte[] { 'd', 'a', 't', 'a', ':', (byte) 0b1111_1000, 'f', 'o', 'o', '\n', '\n' }),
                        Collections.emptyList()));
    }

    private void testReset(String firstResponse, String secondResponse, List<InboundSseEvent> expectedEvents) {
        SseEventSourceImpl eventSource = new SseEventSourceImpl(null, null, 500, TimeUnit.MILLISECONDS);
        SseParser parser = eventSource.getSseParser();
        List<InboundSseEvent> receivedEvents = new ArrayList<>();
        eventSource.register(receivedEvents::add);
        parser.handle(Buffer.buffer(firstResponse));
        parser.reset();
        parser.handle(Buffer.buffer(secondResponse));
        Assertions.assertEquals(expectedEvents, receivedEvents);
    }

    private void testParser(String event, String data, String comment, String lastId, String name, long reconnectDelay) {
        testParser(Collections.singletonList(event), Collections.singletonList(new InboundSseEventImpl(null, null)
                .setData(data)
                .setComment(comment)
                .setId(lastId)
                .setName(name)
                .setReconnectDelay(reconnectDelay)));
    }

    private void testParser(List<String> events, List<InboundSseEvent> expectedEvents) {
        testParserWithBytes(events.stream().map(str -> str.getBytes(StandardCharsets.UTF_8)).collect(Collectors.toList()),
                expectedEvents);
    }

    private void testParserWithBytes(List<byte[]> events, List<InboundSseEvent> expectedEvents) {
        SseEventSourceImpl eventSource = new SseEventSourceImpl(null, null, 500, TimeUnit.MILLISECONDS);
        SseParser parser = eventSource.getSseParser();
        CountDownLatch latch = new CountDownLatch(expectedEvents.size());
        List<InboundSseEvent> receivedEvents = Collections.synchronizedList(new ArrayList<>(expectedEvents.size()));
        eventSource.register(evt -> {
            latch.countDown();
            receivedEvents.add(evt);
        });
        for (byte[] event : events) {
            parser.handle(Buffer.buffer(event));
        }
        // this is really synchronous, so we can't time out
        try {
            latch.await(1, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
        Assertions.assertEquals(expectedEvents, receivedEvents);
    }
}
