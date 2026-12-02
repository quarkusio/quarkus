package io.quarkus.deployment.pkg.steps;

import static io.quarkus.deployment.pkg.steps.TreeShakeInputFixture.classReferencing;
import static io.quarkus.deployment.pkg.steps.TreeShakeInputFixture.keptDependencyClasses;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Roots declared by metadata bundled in a dependency, such as its {@code META-INF/native-image} configuration,
 * apply only if a class of that dependency is reachable.
 */
class JarTreeShakeDeclaredRootsTest {

    private static final String LIB = "org.acme:lib";
    private static final String OTHER = "org.acme:other";
    private static final String METADATA = "org.acme:metadata";

    @Test
    void declaredRootIsKeptWhenDeclaringDependencyIsReachable() {
        JarTreeShakeInput input = TreeShakeInputFixture.builder()
                .application(classReferencing("app.App", "lib.Used"))
                .dependency(LIB,
                        classReferencing("lib.Used"),
                        classReferencing("lib.Reflected", "lib.Helper"),
                        classReferencing("lib.Helper"),
                        classReferencing("lib.Other"))
                .declaredRoot(LIB, "lib.Reflected")
                .build();

        assertThat(keptDependencyClasses(input)).containsExactlyInAnyOrder("lib.Used", "lib.Reflected", "lib.Helper");
    }

    @Test
    void declaredRootIsRemovedWhenDeclaringDependencyIsUnreachable() {
        JarTreeShakeInput input = TreeShakeInputFixture.builder()
                .application(classReferencing("app.App"))
                .dependency(LIB,
                        classReferencing("lib.Reflected", "lib.Helper"),
                        classReferencing("lib.Helper"))
                .declaredRoot(LIB, "lib.Reflected")
                .build();

        // lib.Reflected belongs to the declaring dependency, but being reached only through the dependency's own
        // metadata doesn't make the dependency reachable
        assertThat(keptDependencyClasses(input)).isEmpty();
    }

    @Test
    void declaredRootInAnotherDependencyIsRemovedWhenDeclaringDependencyIsUnreachable() {
        JarTreeShakeInput input = TreeShakeInputFixture.builder()
                .application(classReferencing("app.App", "other.Used"))
                .dependency(LIB, classReferencing("lib.Unused"))
                .dependency(OTHER,
                        classReferencing("other.Used"),
                        classReferencing("other.Reflected"))
                .declaredRoot(LIB, "other.Reflected")
                .build();

        assertThat(keptDependencyClasses(input)).containsExactly("other.Used");
    }

    @Test
    void declaredRootInAnotherDependencyIsKeptWhenDeclaringDependencyIsReachable() {
        JarTreeShakeInput input = TreeShakeInputFixture.builder()
                .application(classReferencing("app.App", "lib.Used"))
                .dependency(LIB, classReferencing("lib.Used"))
                .dependency(OTHER,
                        classReferencing("other.Reflected"),
                        classReferencing("other.Unused"))
                .declaredRoot(LIB, "other.Reflected")
                .build();

        assertThat(keptDependencyClasses(input)).containsExactlyInAnyOrder("lib.Used", "other.Reflected");
    }

    @Test
    void dependencyReachedThroughAnotherDependencysDeclaredRootReleasesItsRoots() {
        JarTreeShakeInput input = TreeShakeInputFixture.builder()
                .application(classReferencing("app.App", "lib.Used"))
                .dependency(LIB, classReferencing("lib.Used"))
                .dependency(OTHER,
                        classReferencing("other.Reflected"),
                        classReferencing("other.ReflectedByOther"),
                        classReferencing("other.Unused"))
                .declaredRoot(LIB, "other.Reflected")
                .declaredRoot(OTHER, "other.ReflectedByOther")
                .build();

        assertThat(keptDependencyClasses(input))
                .containsExactlyInAnyOrder("lib.Used", "other.Reflected", "other.ReflectedByOther");
    }

    @Test
    void rootDeclaredByMultipleDependenciesIsKeptWhenAnyOfThemIsReachable() {
        JarTreeShakeInput input = TreeShakeInputFixture.builder()
                .application(classReferencing("app.App", "other.Used"))
                .dependency(LIB,
                        classReferencing("lib.Unused"),
                        classReferencing("lib.Reflected"))
                .dependency(OTHER, classReferencing("other.Used"))
                .declaredRoot(LIB, "lib.Reflected")
                .declaredRoot(OTHER, "lib.Reflected")
                .build();

        assertThat(keptDependencyClasses(input)).containsExactlyInAnyOrder("other.Used", "lib.Reflected");
    }

    @Test
    void declaredRootIsAlsoAnUnconditionalRoot() {
        JarTreeShakeInput input = TreeShakeInputFixture.builder()
                .application(classReferencing("app.App"))
                .dependency(LIB, classReferencing("lib.Reflected"))
                .declaredRoot(LIB, "lib.Reflected")
                .root("lib.Reflected")
                .build();

        assertThat(keptDependencyClasses(input)).containsExactly("lib.Reflected");
    }

    @Test
    void dependencyReachedThroughHigherVersionReferenceReleasesItsDeclaredRoots() {
        JarTreeShakeInput input = TreeShakeInputFixture.builder()
                .application(classReferencing("app.App", "lib.A"))
                .dependency(LIB, classReferencing("lib.A"))
                .dependency(OTHER,
                        classReferencing("other.B"),
                        classReferencing("other.Reflected"),
                        classReferencing("other.Unused"))
                .higherVersion(classReferencing("lib.A", "other.B"))
                .declaredRoot(OTHER, "other.Reflected")
                .build();

        assertThat(keptDependencyClasses(input)).containsExactlyInAnyOrder("lib.A", "other.B", "other.Reflected");
    }

    @Test
    void declaredRootOfExcludedDependencyIsUnconditional() {
        JarTreeShakeInput input = TreeShakeInputFixture.builder()
                .application(classReferencing("app.App"))
                .dependency(LIB, classReferencing("lib.Unused"))
                .dependency(OTHER,
                        classReferencing("other.Reflected"),
                        classReferencing("other.Unused"))
                .excludedArtifact(LIB)
                .declaredRoot(LIB, "other.Reflected")
                .build();

        assertThat(keptDependencyClasses(input)).containsExactlyInAnyOrder("lib.Unused", "other.Reflected");
    }

    @Test
    void declaredRootOfDependencyWithoutClassesIsUnconditional() {
        JarTreeShakeInput input = TreeShakeInputFixture.builder()
                .application(classReferencing("app.App"))
                .dependency(OTHER,
                        classReferencing("other.Reflected"),
                        classReferencing("other.Unused"))
                // a metadata-only artifact describing another library
                .declaredRoot(METADATA, "other.Reflected")
                .build();

        assertThat(keptDependencyClasses(input)).containsExactly("other.Reflected");
    }

    @Test
    void unconditionalRootInDependencyReleasesItsDeclaredRoots() {
        JarTreeShakeInput input = TreeShakeInputFixture.builder()
                .application(classReferencing("app.App"))
                .dependency(LIB,
                        classReferencing("lib.Feature"),
                        classReferencing("lib.Reflected"),
                        classReferencing("lib.Unused"))
                // e.g. a native-image feature, which runs whether or not the dependency is otherwise used
                .root("lib.Feature")
                .declaredRoot(LIB, "lib.Reflected")
                .build();

        assertThat(keptDependencyClasses(input)).containsExactlyInAnyOrder("lib.Feature", "lib.Reflected");
    }
}
