package io.quarkus.arc.deployment;

import io.quarkus.arc.runtime.BeanContainer;
import io.quarkus.builder.item.EmptyBuildItem;

/**
 * Marks the service which owns the lifetime of the CDI bean instances, so that legacy recorder steps can be
 * ordered against it.
 * <p>
 * A {@code @Record} step which uses beans — anything reaching {@code Arc.container()}, a {@link BeanContainer},
 * or an injected bean instance — should declare {@code @Consume(BeanLifetimeBuildItem.class)}. Doing so places
 * that step's node after the {@link BeanContainer#BEANS_SERVICE} service in the service graph, which has two
 * consequences: the beans are up by the time the step runs, and, because the step's node counts as a live
 * dependent of the service, the beans are not destroyed until the step has run. The latter matters during a
 * failed startup, where the stop cascade for one part of the graph can otherwise overlap with steps elsewhere
 * that have yet to run.
 * <p>
 * Steps already converted to services express the same thing directly, with
 * {@code after(BeanContainer.BEANS_SERVICE)}; this build item exists only for steps that have not been
 * converted yet.
 */
public final class BeanLifetimeBuildItem extends EmptyBuildItem {
}
