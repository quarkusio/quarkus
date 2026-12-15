package io.quarkus.rest.client.reactive;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestStreamElementType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.vertx.web.Route;
import io.smallrye.mutiny.Multi;
import io.vertx.ext.web.RoutingContext;

/**
 * A response read as a {@link Multi} to its end leaves its connection to the pool, as any other response does. Closing
 * it there would fail a request that is meanwhile sent on it with "Connection was closed".
 */
public class MultiConnectionReuseTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(Client.class, Routes.class));

    @TestHTTPResource
    URI uri;

    @BeforeEach
    void clearPorts() {
        Routes.clientPorts.clear();
    }

    @Test
    void completedChunkedResponseKeepsItsConnection() {
        Client client = QuarkusRestClientBuilder.newBuilder().baseUri(uri).build(Client.class);

        assertThat(client.bytes().collect().asList().await().atMost(Duration.ofSeconds(10))).isNotEmpty();
        assertThat(client.bytes().collect().asList().await().atMost(Duration.ofSeconds(10))).isNotEmpty();

        assertThat(Routes.clientPorts).hasSize(2);
        assertThat(Routes.clientPorts.get(1)).isEqualTo(Routes.clientPorts.get(0));
    }

    @Test
    void completedNewlineDelimitedResponseKeepsItsConnection() {
        Client client = QuarkusRestClientBuilder.newBuilder().baseUri(uri).build(Client.class);

        assertThat(client.ndjson().collect().asList().await().atMost(Duration.ofSeconds(10)))
                .containsExactly("one", "two");
        assertThat(client.ndjson().collect().asList().await().atMost(Duration.ofSeconds(10)))
                .containsExactly("one", "two");

        assertThat(Routes.clientPorts).hasSize(2);
        assertThat(Routes.clientPorts.get(1)).isEqualTo(Routes.clientPorts.get(0));
    }

    @Path("/reuse")
    public interface Client {

        @GET
        @Path("/bytes")
        @Produces(MediaType.APPLICATION_OCTET_STREAM)
        Multi<byte[]> bytes();

        @GET
        @Path("/ndjson")
        @Produces("application/x-ndjson")
        @RestStreamElementType(MediaType.TEXT_PLAIN)
        Multi<String> ndjson();
    }

    public static class Routes {

        static final List<Integer> clientPorts = new CopyOnWriteArrayList<>();

        @Route(path = "/reuse/bytes", methods = Route.HttpMethod.GET)
        void bytes(RoutingContext context) {
            clientPorts.add(context.request().remoteAddress().port());
            context.response()
                    .putHeader("Content-Type", MediaType.APPLICATION_OCTET_STREAM)
                    .end("some bytes");
        }

        @Route(path = "/reuse/ndjson", methods = Route.HttpMethod.GET)
        void ndjson(RoutingContext context) {
            clientPorts.add(context.request().remoteAddress().port());
            context.response()
                    .putHeader("Content-Type", "application/x-ndjson")
                    .end("one\ntwo\n");
        }
    }
}
