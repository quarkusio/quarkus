package io.quarkus.micrometer.runtime.config.runtime;

import java.util.List;
import java.util.Optional;

import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "quarkus.micrometer.binder.vertx.event-bus")
@ConfigRoot(phase = ConfigPhase.RUN_TIME)
public interface VertxEventBusConfig {
    /**
     * Comma-separated list of regular expressions used to specify address
     * labels in event bus metrics.
     *
     * Each entry has the form `pattern=replacement`. An address that fully
     * matches a pattern uses the replacement, taken literally, as the value of
     * the address label. Patterns are tried in the order they are listed, and
     * the first match wins. This reduces the cardinality of address label values
     * when addresses contain generated parts.
     *
     * For example, if `transient\\\\.[0-9a-f-]+=transient.{id}` is specified
     * in this list, messages and handlers on `transient.3f9a-11` and
     * `transient.77b0-02` are measured with the address label `transient.{id}`.
     * Note that backslashes must be double escaped as `\\\\`.
     *
     * @asciidoclet
     */
    Optional<List<String>> matchPatterns();

    /**
     * Comma-separated list of regular expressions defining event bus addresses
     * that should be ignored (not measured).
     *
     * They are applied after `match-patterns`, to the resulting address label value.
     *
     * @asciidoclet
     */
    Optional<List<String>> ignorePatterns();

    /**
     * Maximum number of unique address tag values allowed. After the max number of
     * tag values is reached, event bus metrics for additional addresses are not recorded,
     * and a warning is logged once.
     *
     * Use `match-patterns` to group addresses that contain generated parts.
     *
     * @asciidoclet
     */
    @WithDefault("100")
    int maxAddressTags();
}
