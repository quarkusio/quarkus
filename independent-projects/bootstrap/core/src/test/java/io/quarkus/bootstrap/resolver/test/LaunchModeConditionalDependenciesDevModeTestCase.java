package io.quarkus.bootstrap.resolver.test;

import io.quarkus.bootstrap.app.QuarkusBootstrap;

public class LaunchModeConditionalDependenciesDevModeTestCase extends LaunchModeConditionalDependenciesTestBase {

    @Override
    protected QuarkusBootstrap.Mode getBootstrapMode() {
        return QuarkusBootstrap.Mode.DEV;
    }

    @Override
    protected boolean isLaunchModeConditionSatisfied() {
        return true;
    }
}
