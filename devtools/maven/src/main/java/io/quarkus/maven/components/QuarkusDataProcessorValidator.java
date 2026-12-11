package io.quarkus.maven.components;

import java.util.Collection;
import java.util.List;

/**
 * Detects modules that use Quarkus Data with Hibernate but are compiled with the plain
 * {@code org.hibernate.orm:hibernate-processor} instead of {@code io.quarkus:quarkus-data-processor}.
 * <p>
 * The plain Hibernate processor generates repository implementations that are not suitable for Quarkus. This is not
 * detected by the compiler, and can fail at run time in subtle ways, so we want to report it before the Java compiler runs.
 */
final class QuarkusDataProcessorValidator {

    static final String QUARKUS_DATA_HIBERNATE = "io.quarkus:quarkus-data-hibernate";
    static final String QUARKUS_DATA_PROCESSOR = "io.quarkus:quarkus-data-processor";
    static final String HIBERNATE_PROCESSOR = "org.hibernate.orm:hibernate-processor";
    static final String HIBERNATE_PROCESSOR_CLASS = "org.hibernate.processor.HibernateProcessor";

    private QuarkusDataProcessorValidator() {
    }

    /**
     * @param classpath {@code groupId:artifactId} of the artifacts on the compile classpath
     * @param processorPaths {@code groupId:artifactId} of the configured annotation processor paths,
     *        empty when none is configured, in which case the processors are discovered on the compile classpath
     * @param processorClasses explicitly configured annotation processor class names, empty to discover them
     * @param processingDisabled whether annotation processing is disabled ({@code proc=none})
     * @return the error message, or {@code null} if there is no problem
     */
    static String validate(Collection<String> classpath, List<String> processorPaths, List<String> processorClasses,
            boolean processingDisabled) {
        if (processingDisabled || !classpath.contains(QUARKUS_DATA_HIBERNATE)) {
            return null;
        }
        if (!processorClasses.isEmpty() && !processorClasses.contains(HIBERNATE_PROCESSOR_CLASS)) {
            // the Hibernate processor is not going to run at all
            return null;
        }
        final Collection<String> processors = processorPaths.isEmpty() ? classpath : processorPaths;
        if (processors.contains(HIBERNATE_PROCESSOR) && !processors.contains(QUARKUS_DATA_PROCESSOR)) {
            return "This module uses '" + QUARKUS_DATA_HIBERNATE + "' but is compiled with the annotation processor '"
                    + HIBERNATE_PROCESSOR + "'. Its generated repositories are not compatible with Quarkus Data and can fail "
                    + "at run time (for example with closed connections). Please use '" + QUARKUS_DATA_PROCESSOR
                    + "' instead: in the maven-compiler-plugin 'annotationProcessorPaths', replace '"
                    + HIBERNATE_PROCESSOR + "' with '" + QUARKUS_DATA_PROCESSOR + "'.";
        }
        return null;
    }
}
