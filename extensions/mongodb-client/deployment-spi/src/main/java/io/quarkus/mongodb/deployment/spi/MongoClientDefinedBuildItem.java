package io.quarkus.mongodb.deployment.spi;

import java.util.Set;

import io.quarkus.builder.item.MultiBuildItem;
import io.quarkus.runtime.util.ProgrammingParadigm;

/**
 * Represents a MongoDB client that has been determined to exist.
 * <p>
 * Each client appears at most once, with the set of paradigms it was defined for: a client bean is registered for
 * each of them. The set is empty for a client that only has build time configuration, and for the default client
 * when nothing requires a MongoDB client: no client bean is registered, but the client can still be configured and
 * created programmatically.
 * <p>
 * Produced from {@link MongoClientRequestBuildItem}, from the injection points of the application and from the build
 * time configuration of the clients.
 */
public final class MongoClientDefinedBuildItem extends MultiBuildItem {
    private static final String DEFAULT_CLIENT_NAME = "<default>";

    private final String name;
    private final Set<ProgrammingParadigm> paradigms;

    public MongoClientDefinedBuildItem(String name, Set<ProgrammingParadigm> paradigms) {
        this.name = name;
        this.paradigms = Set.copyOf(paradigms);
    }

    public String getName() {
        return name;
    }

    public Set<ProgrammingParadigm> getParadigms() {
        return paradigms;
    }

    public boolean isDefault() {
        return DEFAULT_CLIENT_NAME.equals(name);
    }
}
