package io.quarkus.maven.components;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.apache.maven.artifact.Artifact;
import org.apache.maven.execution.AbstractExecutionListener;
import org.apache.maven.execution.ExecutionEvent;
import org.apache.maven.execution.ExecutionListener;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.plugin.PluginParameterExpressionEvaluator;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.component.configurator.expression.ExpressionEvaluationException;
import org.codehaus.plexus.logging.Logger;
import org.codehaus.plexus.util.xml.Xpp3Dom;

import io.quarkus.bootstrap.utils.QuarkusDataProcessorCheck;

/**
 * An {@link ExecutionListener} that validates the annotation processor configuration right before the
 * {@code maven-compiler-plugin} runs. As it is triggered by the compiler mojo itself, it only applies to modules that
 * actually compile Java sources, with the final configuration (including inherited {@code pluginManagement}, executions
 * and profiles). All events are forwarded to the listener that was previously registered.
 */
class CompilerProcessorCheckListener implements ExecutionListener {

    private static final Set<String> COMPILER_GOALS = Set.of("compile", "testCompile");

    private final ExecutionListener delegate;
    private final Logger logger;

    CompilerProcessorCheckListener(ExecutionListener delegate, Logger logger) {
        this.delegate = delegate != null ? delegate : new AbstractExecutionListener();
        this.logger = logger;
    }

    @Override
    public void mojoStarted(ExecutionEvent event) {
        final MojoExecution execution = event.getMojoExecution();
        if (execution != null && "maven-compiler-plugin".equals(execution.getArtifactId())
                && "org.apache.maven.plugins".equals(execution.getGroupId())
                && COMPILER_GOALS.contains(execution.getGoal())) {
            check(event.getSession(), event.getProject(), execution);
        }
        delegate.mojoStarted(event);
    }

    private void check(MavenSession session, MavenProject project, MojoExecution execution) {
        // the mojo is started even when it will not compile anything: only validate modules that really invoke the compiler
        final Xpp3Dom config = execution.getConfiguration();
        final var evaluator = new PluginParameterExpressionEvaluator(session, execution);
        final boolean test = "testCompile".equals(execution.getGoal());
        if (isTrue(evaluator, config, "skip") || isTrue(evaluator, config, test ? "skipTests" : "skipMain")
                || !hasJavaSources(test ? project.getTestCompileSourceRoots() : project.getCompileSourceRoots())) {
            return;
        }
        if (isSkipped(session, project)) {
            return;
        }
        final Set<String> classpath = new HashSet<>();
        for (Artifact a : project.getArtifacts()) {
            classpath.add(a.getGroupId() + ":" + a.getArtifactId());
        }
        // the javac options can also be passed as raw arguments
        final List<String> arguments = compilerArguments(evaluator, config);
        final List<String> processorClasses = values(evaluator,
                config == null ? null : config.getChild("annotationProcessors"));
        for (int i = 0; i < arguments.size() - 1; i++) {
            if ("-processor".equals(arguments.get(i))) {
                processorClasses.addAll(List.of(arguments.get(i + 1).split(",")));
            }
        }
        final boolean processingDisabled = arguments.contains("-proc:none")
                || (config != null && config.getChild("proc") != null
                        && "none".equals(evaluate(evaluator, config.getChild("proc"))));
        final String error = QuarkusDataProcessorCheck.validate(classpath,
                coordinates(evaluator, config == null ? null : config.getChild("annotationProcessorPaths")),
                true, processorClasses, processingDisabled);
        if (error != null) {
            logger.debug("Failing " + project.getArtifactId() + ":" + execution.getGoal() + ": " + error);
            throw new IllegalStateException(error);
        }
    }

    private static boolean isSkipped(MavenSession session, MavenProject project) {
        final String property = QuarkusDataProcessorCheck.SKIP_PROPERTY;
        String value = session.getUserProperties().getProperty(property);
        if (value == null) {
            value = project.getProperties().getProperty(property);
        }
        if (value == null) {
            value = System.getProperty(property);
        }
        return value != null && (value.isEmpty() || Boolean.parseBoolean(value));
    }

    private static boolean isTrue(PluginParameterExpressionEvaluator evaluator, Xpp3Dom config, String parameter) {
        // the parameters are also settable from the command line, e.g. -Dmaven.main.skip
        final Xpp3Dom child = config == null ? null : config.getChild(parameter);
        return child != null && Boolean.parseBoolean(evaluate(evaluator, child));
    }

    private static String evaluate(PluginParameterExpressionEvaluator evaluator, Xpp3Dom node) {
        final String value = node.getValue();
        if (value == null) {
            return null;
        }
        try {
            final Object evaluated = evaluator.evaluate(value);
            return evaluated == null ? null : evaluated.toString();
        } catch (ExpressionEvaluationException e) {
            return value;
        }
    }

    private static boolean hasJavaSources(List<String> sourceRoots) {
        for (String root : sourceRoots) {
            final Path dir = Path.of(root);
            if (Files.isDirectory(dir)) {
                try (Stream<Path> files = Files.walk(dir)) {
                    if (files.anyMatch(f -> f.getFileName().toString().endsWith(".java"))) {
                        return true;
                    }
                } catch (IOException | UncheckedIOException e) {
                    // can't tell, let's assume there are sources
                    return true;
                }
            }
        }
        return false;
    }

    private static List<String> coordinates(PluginParameterExpressionEvaluator evaluator, Xpp3Dom paths) {
        final List<String> result = new ArrayList<>();
        if (paths != null) {
            for (Xpp3Dom path : paths.getChildren()) {
                final Xpp3Dom groupId = path.getChild("groupId");
                final Xpp3Dom artifactId = path.getChild("artifactId");
                if (groupId != null && artifactId != null) {
                    result.add(evaluate(evaluator, groupId) + ":" + evaluate(evaluator, artifactId));
                }
            }
        }
        return result;
    }

    private static List<String> compilerArguments(PluginParameterExpressionEvaluator evaluator, Xpp3Dom config) {
        final List<String> result = new ArrayList<>();
        if (config != null) {
            final Xpp3Dom compilerArgs = config.getChild("compilerArgs");
            if (compilerArgs != null) {
                for (Xpp3Dom arg : compilerArgs.getChildren()) {
                    final String value = evaluate(evaluator, arg);
                    if (value != null) {
                        result.add(value.trim());
                    }
                }
            }
            // the deprecated single string parameter, with the options separated by spaces
            final Xpp3Dom compilerArgument = config.getChild("compilerArgument");
            final String value = compilerArgument == null ? null : evaluate(evaluator, compilerArgument);
            if (value != null && !value.isBlank()) {
                result.addAll(List.of(value.trim().split("\\s+")));
            }
        }
        return result;
    }

    private static List<String> values(PluginParameterExpressionEvaluator evaluator, Xpp3Dom parent) {
        final List<String> result = new ArrayList<>();
        if (parent != null) {
            for (Xpp3Dom child : parent.getChildren()) {
                result.add(evaluate(evaluator, child));
            }
        }
        return result;
    }

    @Override
    public void projectDiscoveryStarted(ExecutionEvent event) {
        delegate.projectDiscoveryStarted(event);
    }

    @Override
    public void sessionStarted(ExecutionEvent event) {
        delegate.sessionStarted(event);
    }

    @Override
    public void sessionEnded(ExecutionEvent event) {
        delegate.sessionEnded(event);
    }

    @Override
    public void projectSkipped(ExecutionEvent event) {
        delegate.projectSkipped(event);
    }

    @Override
    public void projectStarted(ExecutionEvent event) {
        delegate.projectStarted(event);
    }

    @Override
    public void projectSucceeded(ExecutionEvent event) {
        delegate.projectSucceeded(event);
    }

    @Override
    public void projectFailed(ExecutionEvent event) {
        delegate.projectFailed(event);
    }

    @Override
    public void forkStarted(ExecutionEvent event) {
        delegate.forkStarted(event);
    }

    @Override
    public void forkSucceeded(ExecutionEvent event) {
        delegate.forkSucceeded(event);
    }

    @Override
    public void forkFailed(ExecutionEvent event) {
        delegate.forkFailed(event);
    }

    @Override
    public void mojoSkipped(ExecutionEvent event) {
        delegate.mojoSkipped(event);
    }

    @Override
    public void mojoSucceeded(ExecutionEvent event) {
        delegate.mojoSucceeded(event);
    }

    @Override
    public void mojoFailed(ExecutionEvent event) {
        delegate.mojoFailed(event);
    }

    @Override
    public void forkedProjectStarted(ExecutionEvent event) {
        delegate.forkedProjectStarted(event);
    }

    @Override
    public void forkedProjectSucceeded(ExecutionEvent event) {
        delegate.forkedProjectSucceeded(event);
    }

    @Override
    public void forkedProjectFailed(ExecutionEvent event) {
        delegate.forkedProjectFailed(event);
    }
}
