package io.quarkus.bootstrap.resolver.test;

import io.quarkus.bootstrap.app.QuarkusBootstrap;

public class LaunchModeConditionalDependenciesTestModeTestCase extends LaunchModeConditionalDependenciesTestBase {

    @Override
    protected QuarkusBootstrap.Mode getBootstrapMode() {
        return QuarkusBootstrap.Mode.TEST;
    }

    @Override
    protected boolean isLaunchModeConditionSatisfied() {
        return true;
    }
}
