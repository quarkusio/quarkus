package io.quarkus.deployment.builditem.nativeimage;

import io.quarkus.builder.item.MultiBuildItem;

/**
 * Used to request the {@code -H:+InlineBeforeAnalysis} flag during native image build.
 *
 * @deprecated This build item has no effect. GraalVM 25 ignores the {@code InlineBeforeAnalysis} option, and
 *             Quarkus no longer passes it. Do not produce this build item.
 */
@Deprecated(forRemoval = true, since = "4.1")
public final class InlineBeforeAnalysisBuildItem extends MultiBuildItem {
}
