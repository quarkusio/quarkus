package io.quarkus.oidc.client.registration.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.quarkus.oidc.client.registration.ClientMetadata;
import io.quarkus.oidc.client.registration.OidcClientRegistrationConfig;
import io.quarkus.oidc.client.registration.RegisteredClient;
import io.quarkus.oidc.common.runtime.OidcTlsSupport;
import io.quarkus.oidc.common.runtime.OidcWebClient;
import io.vertx.core.json.JsonObject;
import io.vertx.mutiny.core.Vertx;
import io.vertx.mutiny.core.http.HttpServer;

/**
 * The client secret and the registration access token returned by the OIDC provider must not be logged, whatever the
 * log level.
 */
public class ClientSecretsNotLoggedTest {

    private static final String CLIENT_SECRET = "s3cr3t-of-the-registered-client";
    private static final String REGISTRATION_TOKEN = "t0k3n-to-manage-the-registered-client";
    private static final String LOGGER_NAME = "io.quarkus.oidc.client.registration.runtime";

    private final List<String> messages = new CopyOnWriteArrayList<>();
    private final Handler handler = new Handler() {
        @Override
        public void publish(LogRecord record) {
            String message = String.valueOf(record.getMessage());
            if (record.getParameters() != null) {
                for (Object parameter : record.getParameters()) {
                    message += " " + parameter;
                }
            }
            messages.add(message);
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    };

    private Vertx vertx;
    private HttpServer server;
    private OidcWebClient webClient;
    private Logger logger;
    private Level previousLevel;

    @BeforeEach
    public void setUp() {
        logger = Logger.getLogger(LOGGER_NAME);
        previousLevel = logger.getLevel();
        logger.setLevel(Level.ALL);
        handler.setLevel(Level.ALL);
        logger.addHandler(handler);

        vertx = Vertx.vertx();
        server = vertx.createHttpServer()
                .requestHandler(request -> request.body().subscribe().with(body -> {
                    JsonObject json = body.length() == 0 ? new JsonObject().put("client_name", "a") : body.toJsonObject();
                    json.put("client_id", "client-a");
                    json.put("client_secret", CLIENT_SECRET);
                    json.put("registration_access_token", REGISTRATION_TOKEN);
                    json.put("registration_client_uri", "http://localhost:" + request.localAddress().port() + "/client-a");
                    request.response().setStatusCode("/register".equals(request.path()) ? 201 : 200)
                            .endAndForget(json.encode());
                }))
                .listen(0)
                .await().atMost(Duration.ofSeconds(5));
        webClient = OidcWebClient.create(OidcClientRegistrationConfig.builder().build(), OidcTlsSupport.empty(), vertx,
                null, "test");
    }

    @AfterEach
    public void tearDown() {
        logger.removeHandler(handler);
        logger.setLevel(previousLevel);
        webClient.close();
        vertx.closeAndAwait();
    }

    @Test
    public void secretsOfARegisteredClientAreNotLogged() {
        OidcClientRegistrationImpl registration = new OidcClientRegistrationImpl(webClient, 0,
                "http://localhost:" + server.actualPort() + "/register",
                OidcClientRegistrationConfig.builder().build(), null, Map.of(), Map.of());

        RegisteredClient client = registration.registerClient(new ClientMetadata("{\"client_name\":\"a\"}"))
                .await().atMost(Duration.ofSeconds(5));
        assertThat(client.metadata().getClientSecret()).isEqualTo(CLIENT_SECRET);

        client = client.read().await().atMost(Duration.ofSeconds(5));
        client = client.update(new ClientMetadata("{\"client_name\":\"b\"}")).await().atMost(Duration.ofSeconds(5));
        assertThat(client.registrationToken()).isEqualTo(REGISTRATION_TOKEN);

        // the debug messages are logged, otherwise the test proves nothing
        assertThat(messages).anyMatch(message -> message.startsWith("Client has been successfully registered"));
        assertThat(messages).anyMatch(message -> message.startsWith("Current client metadata"));
        assertThat(messages).noneMatch(message -> message.contains(CLIENT_SECRET));
        assertThat(messages).noneMatch(message -> message.contains(REGISTRATION_TOKEN));
    }
}
