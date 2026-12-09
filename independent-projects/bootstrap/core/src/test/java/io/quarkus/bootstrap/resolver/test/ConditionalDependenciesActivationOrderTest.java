package io.quarkus.bootstrap.resolver.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.quarkus.bootstrap.model.ApplicationModel;
import io.quarkus.bootstrap.resolver.ResolverSetupCleanup;
import io.quarkus.bootstrap.resolver.TsArtifact;
import io.quarkus.bootstrap.resolver.TsQuarkusExt;

/**
 * Conditional dependencies activated in the same round depend on different versions of the same artifact,
 * which is not managed by the application. The conditional dependency of the extension closer to the root
 * of the dependency tree, or declared first among dependencies at the same distance from the root, wins,
 * regardless of the order in which the dependencies were visited by concurrent tasks.
 */
public class ConditionalDependenciesActivationOrderTest extends ResolverSetupCleanup {

    private static final int RESOLUTIONS = 20;

    private TsArtifact libX1;
    private TsArtifact libX2;

    @Override
    @BeforeEach
    public void setup() throws Exception {
        super.setup();
        final TsArtifact libP = TsArtifact.jar("lib-p");
        install(libP);
        // lib-x:1 depends on lib-p, lib-x:2 doesn't
        libX1 = TsArtifact.jar("lib-x", "1").addDependency(libP);
        install(libX1);
        libX2 = TsArtifact.jar("lib-x", "2");
        install(libX2);
    }

    @Test
    public void firstDeclaredAtTheSameDistanceWins() throws Exception {
        final TsQuarkusExt extA = extensionWithConditionalDependencyOn("ext-a", libX1);
        final TsQuarkusExt extB = extensionWithConditionalDependencyOn("ext-b", libX2);

        final TsArtifact root = new TsArtifact("root").addDependency(extA).addDependency(extB);
        install(root);

        assertResolvedLibraries(root, "lib-x:1", "lib-p:1");
    }

    @Test
    public void closestToTheRootWins() throws Exception {
        final TsQuarkusExt extDeep = extensionWithConditionalDependencyOn("ext-deep", libX1);
        final TsQuarkusExt extA = new TsQuarkusExt("ext-a");
        extA.addDependency(extDeep);
        install(extA);
        final TsQuarkusExt extB = extensionWithConditionalDependencyOn("ext-b", libX2);

        // ext-deep, a dependency of ext-a, is visited before ext-b in depth-first order but after it in breadth-first order
        final TsArtifact root = new TsArtifact("root").addDependency(extA).addDependency(extB);
        install(root);

        assertResolvedLibraries(root, "lib-x:2");
    }

    /**
     * Creates and installs an extension with a conditional dependency on an extension that depends on the given library.
     */
    private TsQuarkusExt extensionWithConditionalDependencyOn(String artifactId, TsArtifact lib) {
        final TsQuarkusExt conditional = new TsQuarkusExt(artifactId + "-conditional");
        conditional.getRuntime().addDependency(lib);
        install(conditional);
        final TsQuarkusExt ext = new TsQuarkusExt(artifactId);
        ext.setConditionalDeps(conditional);
        install(ext);
        return ext;
    }

    private void assertResolvedLibraries(TsArtifact root, String... expected) throws Exception {
        for (int i = 0; i < RESOLUTIONS; ++i) {
            final ApplicationModel model = resolver.resolveModel(root.toArtifact());
            final Set<String> libs = new HashSet<>();
            for (var dep : model.getRuntimeDependencies()) {
                if (dep.getArtifactId().startsWith("lib-")) {
                    libs.add(dep.getArtifactId() + ":" + dep.getVersion());
                }
            }
            assertThat(libs).as("resolution #%d", i).containsExactlyInAnyOrder(expected);
        }
    }
}
