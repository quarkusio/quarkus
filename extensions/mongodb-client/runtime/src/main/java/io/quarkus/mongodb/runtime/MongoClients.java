package io.quarkus.mongodb.runtime;

import static com.mongodb.AuthenticationMechanism.GSSAPI;
import static com.mongodb.AuthenticationMechanism.MONGODB_AWS;
import static com.mongodb.AuthenticationMechanism.MONGODB_X509;
import static com.mongodb.AuthenticationMechanism.PLAIN;
import static com.mongodb.AuthenticationMechanism.SCRAM_SHA_1;
import static com.mongodb.AuthenticationMechanism.SCRAM_SHA_256;
import static io.quarkus.credentials.CredentialsProvider.PASSWORD_PROPERTY_NAME;
import static io.quarkus.credentials.CredentialsProvider.USER_PROPERTY_NAME;
import static io.quarkus.mongodb.runtime.MongoConfig.nameOrDefault;
import static io.quarkus.mongodb.runtime.MongoConfig.reactiveNameOrDefault;
import static org.bson.codecs.configuration.CodecRegistries.fromProviders;
import static org.bson.codecs.configuration.CodecRegistries.fromRegistries;

import java.lang.annotation.Annotation;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.spi.Bean;
import jakarta.inject.Singleton;

import org.bson.codecs.configuration.CodecProvider;
import org.bson.codecs.configuration.CodecRegistry;
import org.bson.codecs.pojo.ClassModel;
import org.bson.codecs.pojo.Conventions;
import org.bson.codecs.pojo.PojoCodecProvider;
import org.bson.codecs.pojo.PropertyCodecProvider;

import com.mongodb.AuthenticationMechanism;
import com.mongodb.Block;
import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.MongoConfigurationException;
import com.mongodb.MongoCredential;
import com.mongodb.MongoDriverInformation;
import com.mongodb.MongoException;
import com.mongodb.ReadConcern;
import com.mongodb.ReadConcernLevel;
import com.mongodb.ReadPreference;
import com.mongodb.ServerAddress;
import com.mongodb.WriteConcern;
import com.mongodb.client.MongoClient;
import com.mongodb.connection.ClusterConnectionMode;
import com.mongodb.connection.ClusterSettings;
import com.mongodb.connection.ConnectionPoolSettings;
import com.mongodb.connection.ServerSettings;
import com.mongodb.connection.SocketSettings;
import com.mongodb.connection.SslSettings;
import com.mongodb.connection.TransportSettings;
import com.mongodb.event.CommandListener;
import com.mongodb.event.ConnectionPoolListener;
import com.mongodb.reactivestreams.client.ReactiveContextProvider;

import io.netty.channel.socket.nio.NioSocketChannel;
import io.quarkus.credentials.CredentialsProvider;
import io.quarkus.credentials.runtime.CredentialsProviderFinder;
import io.quarkus.mongodb.MongoClientName;
import io.quarkus.mongodb.impl.ReactiveMongoClientImpl;
import io.quarkus.mongodb.reactive.ReactiveMongoClient;
import io.quarkus.tls.TlsConfiguration;
import io.quarkus.tls.TlsConfigurationRegistry;
import io.smallrye.common.annotation.Identifier;
import io.smallrye.config.Secret;
import io.vertx.core.Vertx;
import io.vertx.core.impl.buffer.VertxByteBufAllocator;
import io.vertx.core.internal.VertxInternal;

/**
 * This class is sort of a producer for {@link MongoClient} and {@link ReactiveMongoClient}.
 * <p>
 * It isn't a CDI producer in the literal sense, but it is marked as a bean
 * and its {@code createMongoClient} and {@code createReactiveMongoClient} methods are called at runtime in order to produce
 * the actual client objects.
 */
@Singleton
public class MongoClients {

    private static final Pattern COLON_PATTERN = Pattern.compile(":");
    private static final MongoDriverInformation DRIVER_INFORMATION = MongoDriverInformation
            .builder(MongoDriverInformation.builder().build()).driverName("quarkus").build();
    private final MongoConfig mongoConfig;
    private final MongoClientSupport mongoClientSupport;
    private final Instance<CodecProvider> codecProviders;
    private final TlsConfigurationRegistry tlsConfigurationRegistry;
    private final Instance<PropertyCodecProvider> propertyCodecProviders;
    private final Instance<CommandListener> commandListeners;

    private final Map<String, MongoClient> mongoClients = new ConcurrentHashMap<>();
    private final Map<String, ReactiveMongoClient> reactiveMongoClients = new ConcurrentHashMap<>();
    private final Instance<ReactiveContextProvider> reactiveContextProviders;
    private final Instance<MongoClientCustomizer> customizers;
    private final Vertx vertx;

    public MongoClients(
            MongoConfig mongoConfig,
            MongoClientSupport mongoClientSupport,
            Instance<CodecProvider> codecProviders,
            TlsConfigurationRegistry tlsConfigurationRegistry,
            Instance<PropertyCodecProvider> propertyCodecProviders,
            Instance<CommandListener> commandListeners,
            Instance<ReactiveContextProvider> reactiveContextProviders,
            @Any Instance<MongoClientCustomizer> customizers,
            Vertx vertx) {
        this.mongoConfig = mongoConfig;
        this.mongoClientSupport = mongoClientSupport;
        this.codecProviders = codecProviders;
        this.tlsConfigurationRegistry = tlsConfigurationRegistry;
        this.propertyCodecProviders = propertyCodecProviders;
        this.commandListeners = commandListeners;
        this.reactiveContextProviders = reactiveContextProviders;
        this.customizers = customizers;
        this.vertx = vertx;
    }

    /**
     * Creates an unmanaged {@link MongoClient} using the configuration for a specific client name. Callers must close
     * the client manually.
     * <p>
     * Intended for use by Mongo DB schema management tools.
     *
     * @param clientName the MongoDB client name.
     * @return a {@link MongoClient}
     */
    public MongoClient unmanagedMongoClient(String clientName) throws MongoException {
        MongoClientConfig clientConfig = mongoConfig.clients().get(clientName);
        requireActive(clientConfig, clientName);
        MongoClientSettings mongoConfiguration = createMongoConfiguration(clientConfig, clientName, false);
        return com.mongodb.client.MongoClients.create(mongoConfiguration, DRIVER_INFORMATION);
    }

    MongoClient createMongoClient(String clientName) throws MongoException {
        MongoClientConfig clientConfig = mongoConfig.clients().get(clientName);
        requireActive(clientConfig, clientName);
        return mongoClients.computeIfAbsent(clientName, new Function<String, MongoClient>() {
            @Override
            public MongoClient apply(String s) {
                MongoClientSettings mongoConfiguration = createMongoConfiguration(clientConfig, clientName, false);
                return com.mongodb.client.MongoClients.create(mongoConfiguration, DRIVER_INFORMATION);
            }
        });
    }

    ReactiveMongoClient createReactiveMongoClient(String clientName)
            throws MongoException {
        MongoClientConfig clientConfig = mongoConfig.clients().get(clientName);
        requireActive(clientConfig, clientName);
        return reactiveMongoClients.computeIfAbsent(clientName, new Function<String, ReactiveMongoClient>() {
            @Override
            public ReactiveMongoClient apply(String s) {
                MongoClientSettings mongoConfiguration = createMongoConfiguration(clientConfig, clientName, true);
                com.mongodb.reactivestreams.client.MongoClient client = com.mongodb.reactivestreams.client.MongoClients
                        .create(mongoConfiguration, DRIVER_INFORMATION);
                return new ReactiveMongoClientImpl(client);
            }
        });
    }

    private static void requireActive(MongoClientConfig clientConfig, String clientName) {
        if (!clientConfig.active()) {
            throw new IllegalStateException(String.format("Mongo Client '%s' is not active", clientName));
        }
        if (clientConfig.hosts().isEmpty() && clientConfig.connectionString().isEmpty()) {
            throw new IllegalStateException(String.format(
                    "Mongo Client '%s' is not configured. Set the configuration property '%s' or '%s'.", clientName,
                    MongoConfig.getPropertyName(clientName, "hosts"),
                    MongoConfig.getPropertyName(clientName, "connection-string")));
        }
    }

    private static class ClusterSettingBuilder implements Block<ClusterSettings.Builder> {
        public ClusterSettingBuilder(MongoClientConfig config) {
            this.config = config;
        }

        private final MongoClientConfig config;

        @Override
        public void apply(ClusterSettings.Builder builder) {
            Optional<String> maybeConnectionString = config.connectionString();
            if (maybeConnectionString.isEmpty()) {
                // Parse hosts
                List<ServerAddress> hosts = parseHosts(config.hosts().orElse(List.of()));
                builder.hosts(hosts);

                if (hosts.size() == 1 && config.replicaSetName().isEmpty()) {
                    builder.mode(ClusterConnectionMode.SINGLE);
                } else {
                    builder.mode(ClusterConnectionMode.MULTIPLE);
                }
            }
            if (config.localThreshold().isPresent()) {
                builder.localThreshold(config.localThreshold().get().toMillis(), TimeUnit.MILLISECONDS);
            }

            config.replicaSetName().ifPresent(builder::requiredReplicaSetName);

            if (config.serverSelectionTimeout().isPresent()) {
                builder.serverSelectionTimeout(config.serverSelectionTimeout().get().toMillis(), TimeUnit.MILLISECONDS);
            }
        }
    }

    private static class ConnectionPoolSettingsBuilder implements Block<ConnectionPoolSettings.Builder> {
        public ConnectionPoolSettingsBuilder(MongoClientConfig config, List<ConnectionPoolListener> connectionPoolListeners) {
            this.config = config;
            this.connectionPoolListeners = connectionPoolListeners;
        }

        private final MongoClientConfig config;
        private final List<ConnectionPoolListener> connectionPoolListeners;

        @Override
        public void apply(ConnectionPoolSettings.Builder builder) {
            config.maxPoolSize().ifPresent(builder::maxSize);
            config.minPoolSize().ifPresent(builder::minSize);
            if (config.maxConnectionIdleTime().isPresent()) {
                builder.maxConnectionIdleTime(config.maxConnectionIdleTime().get().toMillis(), TimeUnit.MILLISECONDS);
            }
            if (config.maxConnectionLifeTime().isPresent()) {
                builder.maxConnectionLifeTime(config.maxConnectionLifeTime().get().toMillis(), TimeUnit.MILLISECONDS);
            }
            if (config.maintenanceFrequency().isPresent()) {
                builder.maintenanceFrequency(config.maintenanceFrequency().get().toMillis(), TimeUnit.MILLISECONDS);
            }
            if (config.maintenanceInitialDelay().isPresent()) {
                builder.maintenanceInitialDelay(config.maintenanceInitialDelay().get().toMillis(), TimeUnit.MILLISECONDS);
            }
            for (ConnectionPoolListener connectionPoolListener : connectionPoolListeners) {
                builder.addConnectionPoolListener(connectionPoolListener);
            }
        }
    }

    private static class SslSettingsBuilder implements Block<SslSettings.Builder> {
        private final TlsConfigurationRegistry tlsConfigurationRegistry;

        private final MongoClientConfig config;
        private final boolean disableSslSupport;

        public SslSettingsBuilder(MongoClientConfig config,
                TlsConfigurationRegistry tlsConfigurationRegistry,
                boolean disableSslSupport) {
            this.config = config;
            this.disableSslSupport = disableSslSupport;
            this.tlsConfigurationRegistry = tlsConfigurationRegistry;
        }

        @Override
        public void apply(SslSettings.Builder builder) {
            builder.enabled(!disableSslSupport);
            if (!disableSslSupport) {
                Optional<TlsConfiguration> tlsConfig = TlsConfiguration.from(tlsConfigurationRegistry,
                        config.tlsConfigurationName());
                if (tlsConfig.isPresent()) {
                    // Honor the hostname verification configured at the TLS registry level.
                    // "NONE" disables hostname verification, which maps to allowing invalid host names.
                    boolean insecure = tlsConfig.get().getHostnameVerificationAlgorithm()
                            .map("NONE"::equals).orElse(false);
                    builder.invalidHostNameAllowed(insecure);
                    try {
                        builder.context(tlsConfig.get().createSSLContext());
                    } catch (Exception e) {
                        throw new MongoConfigurationException("Could not configure MongoDB client with TLS registry", e);
                    }
                } else {
                    builder.invalidHostNameAllowed(false);
                }
            }
        }
    }

    private static class SocketSettingsBuilder implements Block<SocketSettings.Builder> {
        public SocketSettingsBuilder(MongoClientConfig config) {
            this.config = config;
        }

        private final MongoClientConfig config;

        @Override
        public void apply(SocketSettings.Builder builder) {
            if (config.connectTimeout().isPresent()) {
                builder.connectTimeout((int) config.connectTimeout().get().toMillis(), TimeUnit.MILLISECONDS);
            }
            if (config.readTimeout().isPresent()) {
                builder.readTimeout((int) config.readTimeout().get().toMillis(), TimeUnit.MILLISECONDS);
            }
        }
    }

    private static class ServerSettingsBuilder implements Block<ServerSettings.Builder> {
        public ServerSettingsBuilder(MongoClientConfig config) {
            this.config = config;
        }

        private final MongoClientConfig config;

        @Override
        public void apply(ServerSettings.Builder builder) {
            if (config.heartbeatFrequency().isPresent()) {
                builder.heartbeatFrequency((int) config.heartbeatFrequency().get().toMillis(), TimeUnit.MILLISECONDS);
            }
        }
    }

    private MongoClientSettings createMongoConfiguration(final MongoClientConfig config, final String name,
            final boolean isReactive) {
        if (config == null) {
            throw new RuntimeException("mongo config is missing for creating mongo client.");
        }
        CodecRegistry defaultCodecRegistry = MongoClientSettings.getDefaultCodecRegistry();

        MongoClientSettings.Builder settings = MongoClientSettings.builder();

        if (isReactive) {
            switch (config.reactiveTransport()) {
                case NETTY:
                    // we supports just NIO for now
                    if (!vertx.isNativeTransportEnabled()) {
                        configureNettyTransport(settings);
                    }
                    break;
                case MONGO:
                    // no-op since this is the default behaviour
                    break;
            }
            reactiveContextProviders.stream().findAny().ifPresent(settings::contextProvider);
        }

        ConnectionString connectionString = null;
        Optional<String> maybeConnectionString = config.connectionString();
        if (maybeConnectionString.isPresent()) {
            connectionString = new ConnectionString(maybeConnectionString.get());
            settings.applyConnectionString(connectionString);
        }

        configureCodecRegistry(defaultCodecRegistry, settings);

        List<CommandListener> commandListenerList = new ArrayList<>();
        for (CommandListener commandListener : commandListeners) {
            commandListenerList.add(commandListener);
        }
        settings.commandListenerList(commandListenerList);

        config.applicationName().ifPresent(settings::applicationName);

        if (config.credentials() != null) {
            MongoCredential credential = createMongoCredential(config, connectionString);
            if (credential != null) {
                settings.credential(credential);
            }
        }

        if (config.writeConcern() != null) {
            WriteConcernConfig wc = config.writeConcern();
            WriteConcern concern = (wc.safe() ? WriteConcern.ACKNOWLEDGED : WriteConcern.UNACKNOWLEDGED)
                    .withJournal(wc.journal());

            if (wc.wTimeout().isPresent()) {
                concern = concern.withWTimeout(wc.wTimeout().get().toMillis(), TimeUnit.MILLISECONDS);
            }

            Optional<String> maybeW = wc.w();
            if (maybeW.isPresent()) {
                String w = maybeW.get();
                if ("majority".equalsIgnoreCase(w)) {
                    concern = concern.withW(w);
                } else {
                    int wInt = Integer.parseInt(w);
                    concern = concern.withW(wInt);
                }
            }
            settings.writeConcern(concern);
            settings.retryWrites(wc.retryWrites());
        }
        if (config.tls() || config.tlsConfigurationName().isPresent()) {
            settings.applyToSslSettings(new SslSettingsBuilder(config,
                    tlsConfigurationRegistry,
                    mongoClientSupport.isDisableSslSupport()));
        }
        settings.applyToClusterSettings(new ClusterSettingBuilder(config));
        settings.applyToServerSettings(new ServerSettingsBuilder(config));
        settings.applyToSocketSettings(new SocketSettingsBuilder(config));

        List<ConnectionPoolListener> connectionPoolListeners = new ArrayList<>();
        for (Function<String, ConnectionPoolListener> connectionPoolListenerFactory : mongoClientSupport
                .getConnectionPoolListenerFactories()) {
            connectionPoolListeners
                    .add(connectionPoolListenerFactory.apply(isReactive ? reactiveNameOrDefault(name) : nameOrDefault(name)));
        }
        connectionPoolListeners.addAll(mongoClientSupport.getConnectionPoolListeners());
        settings.applyToConnectionPoolSettings(new ConnectionPoolSettingsBuilder(config, connectionPoolListeners));

        if (config.readPreference().isPresent()) {
            settings.readPreference(ReadPreference.valueOf(config.readPreference().get()));
        }
        if (config.readConcern().isPresent()) {
            settings.readConcern(new ReadConcern(ReadConcernLevel.fromString(config.readConcern().get())));
        }

        if (config.uuidRepresentation().isPresent()) {
            settings.uuidRepresentation(config.uuidRepresentation().get());
        }

        settings = customize(name, settings);

        return settings.build();
    }

    private void configureNettyTransport(MongoClientSettings.Builder settings) {
        var nettyStreaming = TransportSettings.nettyBuilder()
                .allocator(VertxByteBufAllocator.POOLED_ALLOCATOR)
                .eventLoopGroup(((VertxInternal) vertx).nettyEventLoopGroup())
                .socketChannelClass(NioSocketChannel.class).build();
        settings.transportSettings(nettyStreaming);
    }

    private boolean doesNotHaveClientNameQualifier(Bean<?> bean) {
        for (Annotation qualifier : bean.getQualifiers()) {
            if (qualifier.annotationType().equals(Identifier.class)
                    || qualifier.annotationType().equals(MongoClientName.class)) {
                return false;
            }
        }
        return true;
    }

    private MongoClientSettings.Builder customize(String name, MongoClientSettings.Builder settings) {
        // If the client name is the default one, we use a customizer that does not have a client name qualifier.
        // Otherwise, we use the one that has the qualifier.
        // Note that at build time, we check that we have at most one customizer per client, including for the default one.
        if (MongoConfig.isDefaultClient(name)) {
            var maybe = customizers.handlesStream()
                    .filter(h -> doesNotHaveClientNameQualifier(h.getBean()))
                    .findFirst(); // We have at most one customizer without the qualifier.
            if (maybe.isEmpty()) {
                return settings;
            } else {
                return maybe.get().get().customize(settings);
            }
        } else {
            Instance<MongoClientCustomizer> selected = customizers.select(Identifier.Literal.of(name));
            if (selected.isUnsatisfied()) {
                selected = customizers.select(MongoClientName.Literal.of(name));
            }
            if (selected.isResolvable()) { // We can use resolvable, as we have at most one customizer per client
                return selected.get().customize(settings);
            }
            return settings;
        }
    }

    private void configureCodecRegistry(CodecRegistry defaultCodecRegistry, MongoClientSettings.Builder settings) {
        List<CodecProvider> providers = new ArrayList<>();
        for (CodecProvider codecProvider : codecProviders) {
            providers.add(codecProvider);
        }

        // add pojo codec provider with automatic capabilities
        // it always needs to be the last codec provided
        PojoCodecProvider.Builder pojoCodecProviderBuilder = PojoCodecProvider.builder()
                .automatic(true)
                .conventions(Conventions.DEFAULT_CONVENTIONS);
        // register bson discriminators
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        for (String bsonDiscriminator : mongoClientSupport.getBsonDiscriminators()) {
            try {
                pojoCodecProviderBuilder
                        .register(ClassModel.builder(Class.forName(bsonDiscriminator, true, classLoader))
                                .enableDiscriminator(true).build());
            } catch (ClassNotFoundException e) {
                // Ignore
            }
        }
        // register property codec provider
        for (PropertyCodecProvider propertyCodecProvider : propertyCodecProviders) {
            pojoCodecProviderBuilder.register(propertyCodecProvider);
        }

        CodecRegistry registry = !providers.isEmpty() ? fromRegistries(fromProviders(providers), defaultCodecRegistry,
                fromProviders(pojoCodecProviderBuilder.build()))
                : fromRegistries(defaultCodecRegistry, fromProviders(pojoCodecProviderBuilder.build()));
        settings.codecRegistry(registry);
    }

    private static List<ServerAddress> parseHosts(List<String> addresses) {
        return addresses.stream()
                .map(String::trim)
                .map(new addressParser()).collect(Collectors.toList());
    }

    private static class addressParser implements Function<String, ServerAddress> {
        @Override
        public ServerAddress apply(String address) {
            String[] segments = COLON_PATTERN.split(address);
            if (segments.length == 1) {
                // Host only, default port
                return new ServerAddress(address);
            } else if (segments.length == 2) {
                // Host and port
                return new ServerAddress(segments[0], Integer.parseInt(segments[1]));
            } else {
                throw new IllegalArgumentException("Invalid server address " + address);
            }
        }
    }

    private MongoCredential createMongoCredential(MongoClientConfig config, ConnectionString connectionString) {

        // Get the auth source, or a configured database, or 'admin' as it is the default auth source in MongoDB
        // and null is not allowed.
        String authSource = getAuthSource(config, connectionString);
        // AuthMechanism
        AuthenticationMechanism mechanism = null;
        Optional<String> maybeMechanism = config.credentials().authMechanism();
        if (maybeMechanism.isPresent()) {
            mechanism = getAuthenticationMechanism(maybeMechanism.get());
        }

        UsernamePassword usernamePassword = determineUserNamePassword(config.credentials());
        if (usernamePassword == null) {
            if (mechanism == null) {
                return null;
            }
            usernamePassword = new UsernamePassword(null, null);
        }
        // Create the MongoCredential instance.
        String username = usernamePassword.username();
        char[] password = usernamePassword.password();
        MongoCredential credential;
        if (mechanism == GSSAPI) {
            credential = MongoCredential.createGSSAPICredential(username);
        } else if (mechanism == PLAIN) {
            credential = MongoCredential.createPlainCredential(username, authSource, password);
        } else if (mechanism == MONGODB_X509) {
            credential = MongoCredential.createMongoX509Credential(username);
        } else if (mechanism == SCRAM_SHA_1) {
            credential = MongoCredential.createScramSha1Credential(username, authSource, password);
        } else if (mechanism == SCRAM_SHA_256) {
            credential = MongoCredential.createScramSha256Credential(username, authSource, password);
        } else if (mechanism == MONGODB_AWS) {
            credential = MongoCredential.createAwsCredential(username, password);
        } else if (mechanism == null) {
            credential = MongoCredential.createCredential(username, authSource, password);
        } else {
            throw new IllegalArgumentException("Unsupported authentication mechanism " + mechanism);
        }

        //add the properties
        if (!config.credentials().authMechanismProperties().isEmpty()) {
            for (Map.Entry<String, String> entry : config.credentials().authMechanismProperties().entrySet()) {
                credential = credential.withMechanismProperty(entry.getKey(), entry.getValue());
            }
        }

        return credential;
    }

    static String getAuthSource(MongoClientConfig config, ConnectionString connectionString) {
        String authSource = config.credentials().authSource().orElse(null);
        if (authSource != null) {
            return authSource;
        }
        if (connectionString != null) {
            authSource = getAuthSource(connectionString);
            if (authSource != null) {
                return authSource;
            }
        }
        String database = config.database().orElse(null);
        if (database != null) {
            return database;
        }
        if (connectionString != null) {
            database = connectionString.getDatabase();
            if (database != null) {
                return database;
            }
        }
        return "admin";
    }

    private static String getAuthSource(ConnectionString connectionString) {
        String value = null;
        int optionsStart = connectionString.getConnectionString().indexOf('?');
        if (optionsStart == -1) {
            return null;
        }
        for (String option : connectionString.getConnectionString().substring(optionsStart + 1).split("&")) {
            int valueStart = option.indexOf('=');
            if (valueStart != -1 && option.substring(0, valueStart).equalsIgnoreCase("authSource")) {
                value = URLDecoder.decode(option.substring(valueStart + 1), StandardCharsets.UTF_8);
            }
        }
        return value;
    }

    private UsernamePassword determineUserNamePassword(CredentialConfig config) {
        if (config.credentialsProvider().isPresent()) {
            String beanName = config.credentialsProviderName().orElse(null);
            CredentialsProvider credentialsProvider = CredentialsProviderFinder.find(beanName);
            String name = config.credentialsProvider().get();
            Map<String, String> credentials = credentialsProvider.getCredentialsAsync(name).await().indefinitely();
            String user = credentials.get(USER_PROPERTY_NAME);
            String password = credentials.get(PASSWORD_PROPERTY_NAME);
            return new UsernamePassword(user, password.toCharArray());
        } else {
            String username = config.username().orElse(null);
            if (username == null) {
                return null;
            }
            char[] password = config.password().map(Secret::get).map(String::toCharArray).orElse(null);
            return new UsernamePassword(username, password);
        }
    }

    private AuthenticationMechanism getAuthenticationMechanism(String authMechanism) {
        AuthenticationMechanism mechanism;
        try {
            mechanism = AuthenticationMechanism.fromMechanismName(authMechanism.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid authMechanism '" + authMechanism + "'");
        }
        return mechanism;
    }

    @PreDestroy
    public void stop() {
        for (MongoClient client : mongoClients.values()) {
            if (client != null) {
                client.close();
            }
        }
        for (ReactiveMongoClient reactive : reactiveMongoClients.values()) {
            if (reactive != null) {
                reactive.close();
            }
        }
    }

    private record UsernamePassword(String username, char[] password) {
    }
}
