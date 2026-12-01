package io.quarkus.devtools.project.update.rewrite.operations;

import java.util.Map;

import io.quarkus.devtools.project.BuildTool;
import io.quarkus.devtools.project.update.rewrite.RewriteOperation;

/**
 * Upgrades a Maven plugin to the given version, including when the version is held in a property.
 * A plugin that is already at a newer version is left untouched.
 */
public class UpgradeMavenPluginOperation implements RewriteOperation {

    private final String groupId;
    private final String artifactId;
    private final String newVersion;

    public UpgradeMavenPluginOperation(String groupId, String artifactId, String newVersion) {
        this.groupId = groupId;
        this.artifactId = artifactId;
        this.newVersion = newVersion;
    }

    @Override
    public Map<String, Object> single(BuildTool buildTool) {
        switch (buildTool) {
            case MAVEN:
                return Map.of("org.openrewrite.maven.UpgradePluginVersion",
                        Map.of(
                                "groupId", groupId,
                                "artifactId", artifactId,
                                "newVersion", newVersion));
            default:
                throw new UnsupportedOperationException("This operation is only supported for Maven projects");
        }
    }
}
