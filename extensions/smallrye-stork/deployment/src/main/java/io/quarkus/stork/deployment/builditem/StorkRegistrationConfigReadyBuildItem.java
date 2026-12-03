package io.quarkus.stork.deployment.builditem;

import io.quarkus.builder.item.SimpleBuildItem;

/**
 * Build item used as a marker to indicate that the automatic service registration
 * configuration step has run.
 * <p>
 * The registration configuration is now completed by the runtime service that initializes Stork. This marker no
 * longer orders any build step against it, and no build step in Quarkus consumes it.
 *
 * @deprecated No build step consumes this build item. It is kept only so that third-party build steps that consume
 *             it still build.
 */
@Deprecated(forRemoval = true, since = "4.1")
public final class StorkRegistrationConfigReadyBuildItem extends SimpleBuildItem {

}
