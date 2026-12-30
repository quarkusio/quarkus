package io.quarkus.gradle.tasks;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.Task;
import org.gradle.api.file.FileCollection;
import org.gradle.api.tasks.compile.JavaCompile;

import io.quarkus.bootstrap.utils.QuarkusDataProcessorCheck;

/**
 * Runs right before a {@link JavaCompile} task compiles (it is not run when the task is up-to-date or has no sources),
 * to detect modules that use Quarkus Data with Hibernate but are compiled with the plain
 * {@code org.hibernate.orm:hibernate-processor} instead of {@code io.quarkus:quarkus-data-processor}.
 * <p>
 * The plain Hibernate processor generates repository implementations that are not suitable for Quarkus. This is not
 * detected by the compiler, and can fail at run time in subtle ways.
 * <p>
 * This only uses the inputs of the compile task itself, so it is compatible with the configuration cache. Artifacts are
 * identified by their file name, as the compile classpath and processor path are plain file collections at that point.
 * As a limitation, when the Quarkus Data modules are project dependencies (class directories rather than jars) they are
 * not recognized and the check does nothing; the application build check still applies.
 */
public class QuarkusDataProcessorCheckAction implements Action<Task> {

    private static final Pattern QUARKUS_DATA_HIBERNATE = Pattern.compile("quarkus-data-hibernate(-\\d.*)?\\.jar");
    private static final Pattern QUARKUS_DATA_PROCESSOR = Pattern.compile("quarkus-data-processor(-\\d.*)?\\.jar");
    private static final Pattern HIBERNATE_PROCESSOR = Pattern.compile("hibernate-processor(-\\d.*)?\\.jar");

    @Override
    public void execute(Task task) {
        if (!(task instanceof JavaCompile compile)) {
            return;
        }
        final Collection<String> arguments = compile.getOptions().getCompilerArgs();
        if (arguments.contains("-proc:none")) {
            return;
        }
        // unlike Maven, Gradle does not discover annotation processors on the compile classpath
        final FileCollection processorPath = compile.getOptions().getAnnotationProcessorPath();
        if (processorPath == null || !contains(compile.getClasspath(), QUARKUS_DATA_HIBERNATE)) {
            return;
        }
        if (isSkipped()) {
            return;
        }
        final Set<String> classpath = new HashSet<>();
        classpath.add(QuarkusDataProcessorCheck.QUARKUS_DATA_HIBERNATE);
        final List<String> processors = new ArrayList<>();
        if (contains(processorPath, HIBERNATE_PROCESSOR)) {
            processors.add(QuarkusDataProcessorCheck.HIBERNATE_PROCESSOR);
        }
        if (contains(processorPath, QUARKUS_DATA_PROCESSOR)) {
            processors.add(QuarkusDataProcessorCheck.QUARKUS_DATA_PROCESSOR);
        }
        final String error = QuarkusDataProcessorCheck.validate(classpath, processors, false, List.of(), false);
        if (error != null) {
            throw new GradleException("Task '" + task.getPath() + "': "
                    + error.replace("-D" + QuarkusDataProcessorCheck.SKIP_PROPERTY,
                            "-D" + QuarkusDataProcessorCheck.SKIP_PROPERTY + " (or systemProp."
                                    + QuarkusDataProcessorCheck.SKIP_PROPERTY
                                    + " in gradle.properties)"));
        }
    }

    private static boolean isSkipped() {
        final String value = System.getProperty(QuarkusDataProcessorCheck.SKIP_PROPERTY);
        return value != null && (value.isEmpty() || Boolean.parseBoolean(value));
    }

    private static boolean contains(FileCollection files, Pattern fileName) {
        for (File file : files.getFiles()) {
            if (fileName.matcher(file.getName()).matches()) {
                return true;
            }
        }
        return false;
    }
}
