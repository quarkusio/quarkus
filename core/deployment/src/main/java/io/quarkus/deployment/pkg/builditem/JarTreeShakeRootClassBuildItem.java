package io.quarkus.deployment.pkg.builditem;

import io.quarkus.builder.item.MultiBuildItem;
import io.quarkus.maven.dependency.ArtifactKey;

/**
 * This build item is meant to be internal to {@link io.quarkus.deployment.pkg.steps.JarTreeShakeProcessor},
 * in a sense it's produced and consumed by it.
 * <p>
 * Declares a class that must be treated as a root for jar tree-shake reachability analysis.
 * Any class registered through this build item will not be removed by the tree-shaker,
 * and all classes reachable from it will also be preserved.
 * <p>
 * A root may have a declaring dependency: the dependency whose bundled metadata (e.g. {@code META-INF/native-image}
 * configuration) declares it. Such metadata describes what the code of that dependency does, so the root applies
 * only if a class of its declaring dependency is reachable.
 */
public final class JarTreeShakeRootClassBuildItem extends MultiBuildItem {

    private final String className;
    private final ArtifactKey declaringDependency;

    public JarTreeShakeRootClassBuildItem(String className) {
        this(className, null);
    }

    /**
     * @param className dot-separated name of the root class
     * @param declaringDependency the dependency whose bundled metadata declares the root, or {@code null} if the root
     *        isn't declared by a dependency
     */
    public JarTreeShakeRootClassBuildItem(String className, ArtifactKey declaringDependency) {
        this.className = className;
        this.declaringDependency = declaringDependency;
    }

    public String getClassName() {
        return className;
    }

    /**
     * @return the dependency whose bundled metadata declares this root, or {@code null} if the root isn't declared
     *         by a dependency
     */
    public ArtifactKey getDeclaringDependency() {
        return declaringDependency;
    }
}
