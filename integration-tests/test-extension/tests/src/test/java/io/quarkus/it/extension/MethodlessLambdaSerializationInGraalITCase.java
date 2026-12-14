package io.quarkus.it.extension;

import io.quarkus.test.junit.QuarkusIntegrationTest;

/**
 * In native mode, the lambda round trip depends on the reachability metadata generated from a class-scoped
 * {@code LambdaReflectionBuildItem}, i.e. one without a declaring method.
 */
@QuarkusIntegrationTest
public class MethodlessLambdaSerializationInGraalITCase extends MethodlessLambdaSerializationTestCase {
}
