package io.quarkus.hibernate.reactive.deployment;

import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.BuildSteps;
import io.quarkus.deployment.logging.LogCleanupFilterBuildItem;

@BuildSteps(onlyIf = HibernateReactiveEnabled.class)
public final class HibernateReactiveLogFilter {

    @BuildStep
    void setupLogFilters(BuildProducer<LogCleanupFilterBuildItem> filters) {
        filters.produce(new LogCleanupFilterBuildItem("org.hibernate.reactive.info", "HR000001"));
    }

}
