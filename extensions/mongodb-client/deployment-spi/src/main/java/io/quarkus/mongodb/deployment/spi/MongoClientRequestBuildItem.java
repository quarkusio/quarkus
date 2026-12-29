package io.quarkus.mongodb.deployment.spi;

import io.quarkus.builder.item.MultiBuildItem;
import io.quarkus.runtime.util.ProgrammingParadigm;
import io.quarkus.runtime.util.Reason;

/**
 * Represents a request for a MongoDB client to be created.
 * <p>
 * Extensions can produce this build item to indicate they need a specific MongoDB client, even if the application
 * has no injection point for it.
 * <p>
 * The blocking and the reactive clients are separate driver clients, each with its own connection pool, so a request
 * only covers the client of the given {@link ProgrammingParadigm}.
 * <p>
 * Requests yield a {@link MongoClientDefinedBuildItem} later on.
 */
public final class MongoClientRequestBuildItem extends MultiBuildItem {
    private final String name;
    private final ProgrammingParadigm paradigm;
    private final Reason reason;

    public MongoClientRequestBuildItem(String name, ProgrammingParadigm paradigm, String reason) {
        this(name, paradigm, new Reason(reason));
    }

    public MongoClientRequestBuildItem(String name, ProgrammingParadigm paradigm, Reason reason) {
        this.name = name;
        this.paradigm = paradigm;
        this.reason = reason;
    }

    public String getName() {
        return name;
    }

    public ProgrammingParadigm getParadigm() {
        return paradigm;
    }

    public Reason getReason() {
        return reason;
    }
}
