package io.quarkus.bootstrap.resolver.maven;

import static io.quarkus.bootstrap.util.DependencyUtils.getKey;

import java.util.Objects;

import org.eclipse.aether.collection.DependencyCollectionContext;
import org.eclipse.aether.collection.DependencySelector;
import org.eclipse.aether.graph.Dependency;

import io.quarkus.bootstrap.model.ApplicationModelBuilder;

/**
 * Selects only the transitive dependencies that aren't present in the application model yet.
 * <p>
 * Used to collect the dependencies of an activated conditional dependency, which only adds dependencies
 * that are new to the application: the dependencies already present in the application model, together with their
 * dependencies, are not collected, so they neither override the resolved ones nor take part in version conflict
 * resolution with the new ones.
 * <p>
 * The delegate is always consulted first, so the dependencies that aren't selected here are still recorded by
 * {@link DirectDependencyCollector}, in case it is the delegate.
 */
class NewDependencySelector implements DependencySelector {

    /**
     * Depth of the dependencies selected by the selector derived for the root of the dependency graph,
     * i.e. the dependencies of the collect request, which are always selected.
     */
    private static final int REQUESTED_DEPS_DEPTH = 1;

    private final DependencySelector delegate;
    private final ApplicationModelBuilder appBuilder;
    /**
     * Depth of the dependencies this selector selects, up to the depth of the transitive dependencies.
     */
    private final int depth;

    NewDependencySelector(DependencySelector delegate, ApplicationModelBuilder appBuilder) {
        this(delegate, appBuilder, 0);
    }

    private NewDependencySelector(DependencySelector delegate, ApplicationModelBuilder appBuilder, int depth) {
        this.delegate = Objects.requireNonNull(delegate);
        this.appBuilder = Objects.requireNonNull(appBuilder);
        this.depth = depth;
    }

    @Override
    public boolean selectDependency(Dependency dependency) {
        return delegate.selectDependency(dependency)
                && (depth <= REQUESTED_DEPS_DEPTH || !appBuilder.hasDependency(getKey(dependency.getArtifact())));
    }

    @Override
    public DependencySelector deriveChildSelector(DependencyCollectionContext context) {
        return new NewDependencySelector(delegate.deriveChildSelector(context), appBuilder,
                depth > REQUESTED_DEPS_DEPTH ? depth : depth + 1);
    }

    @Override
    public boolean equals(Object o) {
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        NewDependencySelector that = (NewDependencySelector) o;
        return depth == that.depth && appBuilder == that.appBuilder && delegate.equals(that.delegate);
    }

    @Override
    public int hashCode() {
        return 31 * delegate.hashCode() + depth;
    }
}
