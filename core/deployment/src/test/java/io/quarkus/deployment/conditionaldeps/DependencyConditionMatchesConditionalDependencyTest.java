package io.quarkus.deployment.conditionaldeps;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;

import io.quarkus.bootstrap.model.ApplicationModel;
import io.quarkus.bootstrap.resolver.BootstrapAppModelResolver;
import io.quarkus.bootstrap.resolver.TsArtifact;
import io.quarkus.bootstrap.resolver.TsQuarkusExt;
import io.quarkus.deployment.runnerjar.BootstrapFromOriginalJarTestBase;
import io.quarkus.maven.dependency.ResolvedDependency;

/**
 * {@code ext-c} declares a conditional dependency on {@code ext-d}, which has a dependency condition on {@code ext-b},
 * which is also its own conditional dependency.
 * <p>
 * Conditional dependencies of a conditional extension are considered only once the extension is activated, the same way
 * as in Gradle projects. So {@code ext-b} can't satisfy the dependency condition of {@code ext-d}, and neither of them
 * is added to the application. The legacy model resolver still activates both of them.
 */
public class DependencyConditionMatchesConditionalDependencyTest extends BootstrapFromOriginalJarTestBase {

    private static boolean isLegacyModelResolver() {
        return BootstrapAppModelResolver.isLegacyModelResolver(null);
    }

    @Override
    protected TsArtifact composeApplication() {

        final TsQuarkusExt extA = new TsQuarkusExt("ext-a");

        final TsQuarkusExt extB = new TsQuarkusExt("ext-b");
        extB.setDependencyCondition(extA);

        final TsQuarkusExt extD = new TsQuarkusExt("ext-d");
        extD.setDependencyCondition(extB);
        extD.setConditionalDeps(extB);

        final TsQuarkusExt extC = new TsQuarkusExt("ext-c");
        extC.setConditionalDeps(extD);

        install(extA);
        install(extB);
        install(extC);
        install(extD);

        addToExpectedLib(extA.getRuntime());
        addToExpectedLib(extC.getRuntime());
        if (isLegacyModelResolver()) {
            addToExpectedLib(extB.getRuntime());
            addToExpectedLib(extD.getRuntime());
        }

        return TsArtifact.jar("app")
                .addManagedDependency(platformDescriptor())
                .addManagedDependency(platformProperties())
                .addDependency(extC)
                .addDependency(extA);
    }

    @Override
    protected void assertAppModel(ApplicationModel appModel) {
        var extensions = new HashMap<String, ResolvedDependency>();
        for (var d : appModel.getDependencies()) {
            extensions.put(d.getArtifactId(), d);
        }
        if (isLegacyModelResolver()) {
            assertThat(extensions).hasSize(8);
            return;
        }
        assertThat(extensions).hasSize(4);

        var extA = extensions.get("ext-a");
        assertThat(extA.getDependencies()).isEmpty();
        var extADeployment = extensions.get("ext-a-deployment");
        assertThat(extADeployment.getDependencies()).containsExactly(extA);

        var extC = extensions.get("ext-c");
        assertThat(extC.getDependencies()).isEmpty();
        var extCDeployment = extensions.get("ext-c-deployment");
        assertThat(extCDeployment.getDependencies()).containsExactly(extC);
    }

    @Override
    protected String[] expectedExtensionDependencies() {
        if (isLegacyModelResolver()) {
            return new String[] {
                    "ext-a",
                    "ext-b",
                    "ext-c",
                    "ext-d"
            };
        }
        return new String[] {
                "ext-a",
                "ext-c"
        };
    }
}
