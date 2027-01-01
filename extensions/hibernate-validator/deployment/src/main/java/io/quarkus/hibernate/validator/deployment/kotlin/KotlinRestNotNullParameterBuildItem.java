package io.quarkus.hibernate.validator.deployment.kotlin;

import java.util.List;
import java.util.Set;

import org.jboss.jandex.MethodInfo;

import io.quarkus.builder.item.SimpleBuildItem;

/**
 * The parameters of Kotlin REST methods that require an implicit {@link jakarta.validation.constraints.NotNull} annotation.
 *
 * @see KotlinRestNotNullParameterDiscovery
 */
public final class KotlinRestNotNullParameterBuildItem extends SimpleBuildItem {
    private final List<NotNullParameters> parameters;

    public KotlinRestNotNullParameterBuildItem(List<NotNullParameters> parameters) {
        this.parameters = List.copyOf(parameters);
    }

    public List<NotNullParameters> parameters() {
        return parameters;
    }

    /**
     * A method and the positions of its non-null parameters to annotate.
     */
    public record NotNullParameters(MethodInfo method, Set<Integer> positions) {
        public NotNullParameters {
            positions = Set.copyOf(positions);
        }
    }
}
