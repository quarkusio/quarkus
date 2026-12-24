package io.quarkus.maven;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.StringReader;
import java.util.Set;

import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3DomBuilder;
import org.junit.jupiter.api.Test;

class GenerateCodeMojoTest {
    private static final String PLAIN = "<annotationProcessorPaths><path><groupId>org.hibernate.orm</groupId>"
            + "<artifactId>hibernate-processor</artifactId></path></annotationProcessorPaths>";

    @Test
    void checksOnlyTheMatchingExecution() throws Exception {
        var project = project("testCompile", PLAIN);
        GenerateCodeMojo.checkDataProcessor(project, false);
        assertThatThrownBy(() -> GenerateCodeMojo.checkDataProcessor(project, true))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("org.hibernate.orm:hibernate-processor")
                .hasMessageContaining("io.quarkus:quarkus-data-processor");
    }

    @Test
    void acceptsMissingAndQuarkusProcessors() throws Exception {
        GenerateCodeMojo.checkDataProcessor(project("compile", ""), false);
        var both = PLAIN.replace("</annotationProcessorPaths>", "<path><groupId>io.quarkus</groupId>"
                + "<artifactId>quarkus-data-processor</artifactId></path></annotationProcessorPaths>");
        GenerateCodeMojo.checkDataProcessor(project("compile", both), false);
    }

    private static MavenProject project(String goal, String config) throws Exception {
        var project = new MavenProject();
        project.setArtifacts(Set.of(new DefaultArtifact("io.quarkus", "quarkus-data-hibernate", "1", "compile",
                "jar", null, new DefaultArtifactHandler("jar"))));
        var compiler = new Plugin();
        compiler.setArtifactId("maven-compiler-plugin");
        var execution = new PluginExecution();
        execution.setId("default-" + goal);
        execution.addGoal(goal);
        execution.setConfiguration(Xpp3DomBuilder.build(new StringReader("<configuration>" + config + "</configuration>")));
        compiler.addExecution(execution);
        project.getBuild().addPlugin(compiler);
        return project;
    }
}
