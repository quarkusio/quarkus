package io.quarkus.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.codehaus.plexus.util.ReflectionUtils;
import org.jboss.jandex.Index;
import org.jboss.jandex.Indexer;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.quarkus.devmcp.spi.deployment.DevMcpBuildTimeTool;
import io.quarkus.devmcp.spi.deployment.DevMcpParam;
import io.quarkus.devtools.utils.SkillComposer;

public class AggregateSkillsMojoTest {

    @DevMcpBuildTimeTool(name = "simpleAction", description = "A simple action")
    static class SimpleProcessor {
    }

    @DevMcpBuildTimeTool(name = "actionWithParams", description = "Action with parameters", params = {
            @DevMcpParam(name = "className", description = "The test class name"),
            @DevMcpParam(name = "methodName", description = "The method name", required = false)
    })
    static class ProcessorWithParams {
    }

    @DevMcpBuildTimeTool(name = "firstAction", description = "First action")
    @DevMcpBuildTimeTool(name = "secondAction", description = "Second action")
    static class MultiToolProcessor {
    }

    static class NoAnnotationProcessor {
    }

    @Test
    public void scanSimpleAnnotation() throws IOException {
        Index index = indexClasses(SimpleProcessor.class);
        List<SkillComposer.McpToolInfo> tools = AggregateSkillsMojo.scanBuildTimeToolAnnotations(index);

        assertEquals(1, tools.size());
        assertEquals("simpleAction", tools.get(0).name());
        assertEquals("A simple action", tools.get(0).description());
        assertNull(tools.get(0).parameters());
    }

    @Test
    public void scanAnnotationWithParameters() throws IOException {
        Index index = indexClasses(ProcessorWithParams.class);
        List<SkillComposer.McpToolInfo> tools = AggregateSkillsMojo.scanBuildTimeToolAnnotations(index);

        assertEquals(1, tools.size());
        assertEquals("actionWithParams", tools.get(0).name());
        assertNotNull(tools.get(0).parameters());
        assertEquals(2, tools.get(0).parameters().size());
        assertEquals("The test class name", tools.get(0).parameters().get("className").description());
        assertTrue(tools.get(0).parameters().get("className").required());
        assertEquals("The method name", tools.get(0).parameters().get("methodName").description());
        assertFalse(tools.get(0).parameters().get("methodName").required());
    }

    @Test
    public void scanMultipleAnnotations() throws IOException {
        Index index = indexClasses(MultiToolProcessor.class);
        List<SkillComposer.McpToolInfo> tools = AggregateSkillsMojo.scanBuildTimeToolAnnotations(index);

        assertEquals(2, tools.size());
        assertEquals("firstAction", tools.get(0).name());
        assertEquals("First action", tools.get(0).description());
        assertEquals("secondAction", tools.get(1).name());
        assertEquals("Second action", tools.get(1).description());
    }

    @Test
    public void scanClassWithoutAnnotation() throws IOException {
        Index index = indexClasses(NoAnnotationProcessor.class);
        List<SkillComposer.McpToolInfo> tools = AggregateSkillsMojo.scanBuildTimeToolAnnotations(index);

        assertTrue(tools.isEmpty());
    }

    @Test
    public void aggregateCopiesSkillModules(@TempDir Path tempDir) throws Exception {
        Path extensions = tempDir.resolve("extensions");
        Path foo = createExtension(extensions, "foo", "### Foo patterns");
        Path fooModules = foo.resolve("deployment/src/main/resources/META-INF/quarkus-skill");
        write(fooModules.resolve("references/testing.md"), "# Testing");
        write(fooModules.resolve("references/SKILL.md"), "# Nested");
        write(fooModules.resolve("references/notes.txt"), "not markdown");
        write(fooModules.resolve("SKILL.md"), "must not replace the composed skill");
        write(fooModules.resolve("skill.md"), "must not be copied either");
        createExtension(extensions, "bar", "### Bar patterns");

        Path output = tempDir.resolve("classes");
        AggregateSkillsMojo mojo = new AggregateSkillsMojo();
        ReflectionUtils.setVariableValueInObject(mojo, "outputDirectory", output.toFile());
        ReflectionUtils.setVariableValueInObject(mojo, "extensionsDir", extensions.toFile());
        mojo.execute();

        Path fooSkill = output.resolve("META-INF/skills/quarkus-foo");
        try (Stream<Path> fooFiles = Files.walk(fooSkill)) {
            assertEquals(List.of("SKILL.md", "references/testing.md"),
                    fooFiles.filter(Files::isRegularFile)
                            .map(p -> fooSkill.relativize(p).toString().replace('\\', '/')).sorted()
                            .collect(Collectors.toList()));
        }
        assertTrue(Files.readString(fooSkill.resolve("SKILL.md")).contains("### Foo patterns"));
        assertEquals("# Testing", Files.readString(fooSkill.resolve("references/testing.md")));
        try (Stream<Path> barFiles = Files.list(output.resolve("META-INF/skills/quarkus-bar"))) {
            assertEquals(List.of("SKILL.md"), barFiles.map(p -> p.getFileName().toString()).collect(Collectors.toList()));
        }

        // A second run without clean picks up the change
        write(fooModules.resolve("references/testing.md"), "# Testing v2");
        mojo.execute();
        assertEquals("# Testing v2", Files.readString(fooSkill.resolve("references/testing.md")));
    }

    @Test
    public void aggregateFollowsLinkedSkillModuleDirs(@TempDir Path tempDir) throws Exception {
        Path extensions = tempDir.resolve("extensions");
        Path foo = createExtension(extensions, "foo", "### Foo patterns");
        Path fooModules = foo.resolve("deployment/src/main/resources/META-INF/quarkus-skill");
        Path shared = tempDir.resolve("shared");
        write(shared.resolve("testing.md"), "# Testing");
        Path loop = createExtension(extensions, "loop", "### Loop patterns");
        Path loopModules = loop.resolve("deployment/src/main/resources/META-INF/quarkus-skill");
        Files.createDirectories(fooModules);
        Files.createDirectories(loopModules);
        try {
            Files.createSymbolicLink(fooModules.resolve("references"), shared);
            Files.createSymbolicLink(loopModules.resolve("self"), loopModules);
        } catch (IOException | UnsupportedOperationException e) {
            Assumptions.abort("symbolic links not supported here: " + e);
        }

        Path output = tempDir.resolve("classes");
        AggregateSkillsMojo mojo = new AggregateSkillsMojo();
        ReflectionUtils.setVariableValueInObject(mojo, "outputDirectory", output.toFile());
        ReflectionUtils.setVariableValueInObject(mojo, "extensionsDir", extensions.toFile());
        mojo.execute();

        assertEquals("# Testing",
                Files.readString(output.resolve("META-INF/skills/quarkus-foo/references/testing.md")));
        assertTrue(Files.readString(output.resolve("META-INF/skills/quarkus-loop/SKILL.md")).contains("### Loop patterns"));
    }

    private static Path createExtension(Path extensions, String name, String skill) throws IOException {
        Path extension = extensions.resolve(name);
        write(extension.resolve("deployment/src/main/resources/META-INF/quarkus-skill.md"), skill);
        write(extension.resolve("runtime/src/main/resources/META-INF/quarkus-extension.yaml"),
                "name: \"" + name + "\"\ndescription: \"The " + name + " extension\"\n");
        write(extension.resolve("runtime/pom.xml"), "<project><modelVersion>4.0.0</modelVersion>"
                + "<artifactId>quarkus-" + name + "</artifactId></project>");
        return extension;
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    private static Index indexClasses(Class<?>... classes) throws IOException {
        Indexer indexer = new Indexer();
        for (Class<?> clazz : classes) {
            String classFile = clazz.getName().replace('.', '/') + ".class";
            try (var is = clazz.getClassLoader().getResourceAsStream(classFile)) {
                indexer.index(is);
            }
        }
        return indexer.complete();
    }
}
