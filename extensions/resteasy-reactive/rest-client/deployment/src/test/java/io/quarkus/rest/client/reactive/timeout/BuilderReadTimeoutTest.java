package io.quarkus.rest.client.reactive.timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URI;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.client.api.QuarkusRestClientProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.rest.client.reactive.QuarkusRestClientBuilder;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;

public class BuilderReadTimeoutTest {

    @TestHTTPResource
    URI uri;

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(Client.class, Resource.class));

    @Test
    void shouldTimeoutIfReadTimeoutSetShort() {
        Client client = QuarkusRestClientBuilder.newBuilder()
                .baseUri(uri)
                .readTimeout(1, TimeUnit.SECONDS)
                .build(Client.class);

        RuntimeException exception = assertThrows(RuntimeException.class, client::slow);
        assertThat(exception).hasCauseInstanceOf(TimeoutException.class);
    }

    @Test
    void shouldNotTimeoutOnFastResponse() {
        Client client = QuarkusRestClientBuilder.newBuilder()
                .baseUri(uri)
                .readTimeout(1, TimeUnit.SECONDS)
                .build(Client.class);

        assertThat(client.fast()).isEqualTo("fast-response");
    }

    @Test
    void shouldTimeoutIfIntegerReadTimeoutPropertySetShort() {
        Client client = QuarkusRestClientBuilder.newBuilder()
                .baseUri(uri)
                .property(QuarkusRestClientProperties.READ_TIMEOUT, 1000)
                .build(Client.class);

        assertThatThrownBy(client::slow).hasCauseInstanceOf(TimeoutException.class);
    }

    @Test
    void shouldAcceptLongConnectTimeoutProperty() {
        Client client = QuarkusRestClientBuilder.newBuilder()
                .baseUri(uri)
                .property(QuarkusRestClientProperties.CONNECT_TIMEOUT, 1000L)
                .build(Client.class);

        assertThat(client.fast()).isEqualTo("fast-response");
    }

    @Test
    void shouldTimeoutIfDurationReadTimeoutPropertySetShort() {
        Client client = QuarkusRestClientBuilder.newBuilder()
                .baseUri(uri)
                .property(QuarkusRestClientProperties.READ_TIMEOUT, Duration.ofSeconds(1))
                .build(Client.class);

        assertThatThrownBy(client::slow).hasCauseInstanceOf(TimeoutException.class);
    }

    @Test
    void shouldAcceptDurationConnectTimeoutProperty() {
        Client client = QuarkusRestClientBuilder.newBuilder()
                .baseUri(uri)
                .property(QuarkusRestClientProperties.CONNECT_TIMEOUT, Duration.ofSeconds(1))
                .build(Client.class);

        assertThat(client.fast()).isEqualTo("fast-response");
    }

    @Test
    void shouldRejectStringReadTimeoutProperty() {
        QuarkusRestClientBuilder builder = QuarkusRestClientBuilder.newBuilder()
                .baseUri(uri)
                .property(QuarkusRestClientProperties.READ_TIMEOUT, "1000");

        assertThatThrownBy(() -> builder.build(Client.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(QuarkusRestClientProperties.READ_TIMEOUT)
                .hasMessageContaining(String.class.getName());
    }

    @Test
    void shouldRejectStringConnectTimeoutProperty() {
        QuarkusRestClientBuilder builder = QuarkusRestClientBuilder.newBuilder()
                .baseUri(uri)
                .property(QuarkusRestClientProperties.CONNECT_TIMEOUT, "1000");

        assertThatThrownBy(() -> builder.build(Client.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(QuarkusRestClientProperties.CONNECT_TIMEOUT)
                .hasMessageContaining(String.class.getName());
    }

    @Test
    void shouldNotTimeoutOnDefaultTimeout() {
        Client client = QuarkusRestClientBuilder.newBuilder()
                .baseUri(uri)
                .build(Client.class);

        assertThat(client.slow()).isEqualTo("slow-response");
    }

    @Produces(MediaType.TEXT_PLAIN)
    @Consumes(MediaType.TEXT_PLAIN)
    public static interface Client {
        @GET
        @Path("/slow")
        String slow();

        @GET
        @Path("/fast")
        String fast();
    }

    @Path("/")
    @Produces(MediaType.TEXT_PLAIN)
    @Consumes(MediaType.TEXT_PLAIN)
    public static class Resource {

        @Path("/slow")
        @GET
        public String slow() throws InterruptedException {
            Thread.sleep(5000L);
            return "slow-response";
        }

        @Path("/fast")
        @GET
        public CompletionStage<String> fast() {
            return CompletableFuture.completedFuture("fast-response");
        }

    }
}
