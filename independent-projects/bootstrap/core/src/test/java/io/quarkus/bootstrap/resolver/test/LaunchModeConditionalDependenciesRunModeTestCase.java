package io.quarkus.bootstrap.resolver.test;

import io.quarkus.bootstrap.app.QuarkusBootstrap;

public class LaunchModeConditionalDependenciesRunModeTestCase extends LaunchModeConditionalDependenciesTestBase {

    @Override
    protected QuarkusBootstrap.Mode getBootstrapMode() {
        return QuarkusBootstrap.Mode.RUN;
    }

    @Override
    protected boolean isLaunchModeConditionSatisfied() {
        return true;
    }
}
