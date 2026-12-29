package io.quarkus.mongodb.panache;

import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.enterprise.context.ApplicationScoped;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.mongodb.client.MongoClient;

import io.quarkus.arc.Arc;
import io.quarkus.mongodb.MongoClientName;
import io.quarkus.mongodb.panache.common.MongoEntity;
import io.quarkus.mongodb.panache.reactive.ReactivePanacheMongoEntity;
import io.quarkus.mongodb.reactive.ReactiveMongoClient;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Only the clients used by the Panache entities and repositories are registered: the client named by the entity,
 * blocking or reactive depending on the entity or repository. The default client is not registered when all the
 * entities use a named client.
 */
public class PanacheRequestedMongoClientsTest {
    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(ReactiveEntity.class, BlockingEntity.class,
                    RepositoryEntity.class, BlockingRepository.class, PlainEntity.class))
            .overrideConfigKey("quarkus.devservices.enabled", "false")
            .overrideConfigKey("quarkus.mongodb.reactive-client.connection-string", "mongodb://localhost:9999")
            .overrideConfigKey("quarkus.mongodb.blocking-client.connection-string", "mongodb://localhost:9999")
            .overrideConfigKey("quarkus.mongodb.repository-client.connection-string", "mongodb://localhost:9999")
            .overrideConfigKey("quarkus.mongodb.plain-client.connection-string", "mongodb://localhost:9999");

    @Test
    public void reactiveEntityRequestsTheReactiveClient() {
        MongoClientName name = MongoClientName.Literal.of("reactive-client");
        assertTrue(Arc.container().select(ReactiveMongoClient.class, name).isResolvable());
        assertTrue(Arc.container().select(MongoClient.class, name).isUnsatisfied());
    }

    @Test
    public void blockingEntityRequestsTheBlockingClient() {
        MongoClientName name = MongoClientName.Literal.of("blocking-client");
        assertTrue(Arc.container().select(MongoClient.class, name).isResolvable());
        assertTrue(Arc.container().select(ReactiveMongoClient.class, name).isUnsatisfied());
    }

    @Test
    public void blockingRepositoryRequestsTheBlockingClient() {
        MongoClientName name = MongoClientName.Literal.of("repository-client");
        assertTrue(Arc.container().select(MongoClient.class, name).isResolvable());
        assertTrue(Arc.container().select(ReactiveMongoClient.class, name).isUnsatisfied());
    }

    @Test
    public void entityThatIsNotUsedByPanacheRequestsBothClients() {
        MongoClientName name = MongoClientName.Literal.of("plain-client");
        assertTrue(Arc.container().select(MongoClient.class, name).isResolvable());
        assertTrue(Arc.container().select(ReactiveMongoClient.class, name).isResolvable());
    }

    @Test
    public void defaultClientIsNotRegistered() {
        assertTrue(Arc.container().select(MongoClient.class).isUnsatisfied());
        assertTrue(Arc.container().select(ReactiveMongoClient.class).isUnsatisfied());
    }

    @MongoEntity(clientName = "reactive-client")
    public static class ReactiveEntity extends ReactivePanacheMongoEntity {
        public String field;
    }

    @MongoEntity(clientName = "blocking-client")
    public static class BlockingEntity extends PanacheMongoEntity {
        public String field;
    }

    @MongoEntity(clientName = "repository-client")
    public static class RepositoryEntity {
        public String field;
    }

    @MongoEntity(clientName = "plain-client")
    public static class PlainEntity {
        public String field;
    }

    @ApplicationScoped
    public static class BlockingRepository implements PanacheMongoRepository<RepositoryEntity> {
    }
}
