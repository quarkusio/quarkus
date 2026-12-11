package io.quarkus.vertx.web;

import io.smallrye.mutiny.Multi;

/**
 * Provides utility methods, mainly to handle {@code text/event-stream} responses.
 */
public class ReactiveRoutes {

    /**
     * The content-type to use to indicate you want to produce an JSON Array response, such as in:
     *
     * <pre>
     * {@code
     * &#64;Route(path = "/heroes", produces = ReactiveRoutes.APPLICATION_JSON_CONTENT_TYPE)
     * Multi<Person> heroes() {
     *     return Multi.createFrom().items(
     *             new Person("superman", 1),
     *             new Person("batman", 2),
     *             new Person("spiderman", 3));
     * }
     * }
     * </pre>
     *
     * Note that the array is streamed object per object.
     * Each object is written individually in the response, until the last one.
     */
    public static final String APPLICATION_JSON = "application/json";

    /**
     * The content-type to use to indicate you want to produce a server-sent-event (SSE) stream response, such as in:
     *
     * <pre>
     * {@code
     * &#64;Route(path = "/heroes", produces = ReactiveRoutes.EVENT_STREAM_CONTENT_TYPE)
     * Multi<Person> heroes() {
     *     return Multi.createFrom().items(
     *             new Person("superman", 1),
     *             new Person("batman", 2),
     *             new Person("spiderman", 3));
     * }
     * }
     * </pre>
     *
     */
    public static final String EVENT_STREAM = "text/event-stream";

    /**
     * The content-type to use to indicate you want to produce <a href="http://ndjson.org/">NDJSON stream</a> response,
     * such as in:
     *
     * <pre>
     * {@code
     * &#64;Route(path = "/heroes", produces = ReactiveRoutes.ND_JSON_CONTENT_TYPE)
     * Multi<Person> heroes() {
     *     return Multi.createFrom().items(
     *             new Person("superman", 1),
     *             new Person("batman", 2),
     *             new Person("spiderman", 3));
     * }
     * }
     * </pre>
     *
     * NDJSON stands for <em>Newline Delimited JSON</em>.
     * NDJSON is a convenient format for storing or streaming structured data that may be processed one record at a time:
     * <ol>
     * <li>Line Separator is '\n',</li>
     * <li>Each Line is a valid JSON value.</li>
     * </ol>
     */
    public static final String ND_JSON = "application/x-ndjson";

    /**
     * A content-type providing the same output as {@link #ND_JSON}.
     */
    public static final String JSON_STREAM = "application/stream+json";

    private ReactiveRoutes() {
        // Avoid direct instantiation.
    }

    /**
     * A class allowing to customize how the server sent events are written.
     * <p>
     * The {@code data} section of the resulting event is the JSON representation of the result from {@link #data()}.
     * If {@link #event()} does not return {@code null}, the {@code event} section is written with the result as value.
     * If {@link #id()} is implemented, the {@code id} section uses this value.
     *
     * @param <T> the type of payload, use for the {@code data} section of the event.
     */
    public interface ServerSentEvent<T> {

        /**
         * The {@code event} section.
         *
         * @return the name of the event. If {@code null}, the written event won't have an {@code event} section
         */
        default String event() {
            return null;
        }

        /**
         * The {@code data} section.
         *
         * @return the object that will be encoded to JSON. Must not be {@code null}
         */
        T data();

        /**
         * The {@code id} section.
         * If not implemented, an automatic id is inserted.
         *
         * @return the id
         */
        default long id() {
            return -1L;
        }

    }

}
