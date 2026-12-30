package io.quarkus.deployment.util;

import java.lang.instrument.Instrumentation;

import org.jboss.logging.Logger;

import io.quarkus.changeagent.ClassChangeAgent;

public final class ClassChangeAgentUtil {

    private static final Logger log = Logger.getLogger(ClassChangeAgentUtil.class);

    private ClassChangeAgentUtil() {
    }

    public static Instrumentation getInstrumentation() {
        try {
            return ClassChangeAgent.getInstrumentation();
        } catch (NoClassDefFoundError e) {
            log.debug("ClassChangeAgent is not on the classpath, skipping instrumentation lookup");
            return null;
        }
    }
}
