package io.quarkus.bootstrap.resolver.test;

import io.quarkus.bootstrap.app.QuarkusBootstrap;

public class LaunchModeConditionalDependenciesProdModeTestCase extends LaunchModeConditionalDependenciesTestBase {

    @Override
    protected QuarkusBootstrap.Mode getBootstrapMode() {
        return QuarkusBootstrap.Mode.PROD;
    }

    @Override
    protected boolean isLaunchModeConditionSatisfied() {
        return false;
    }
}
