package io.quarkus.arc.test.shutdown;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Holder for the observations made by {@link ThreadPoolShutdownOrderTest}.
 * <p>
 * These cannot be a static field on the test class itself: {@code QuarkusExtensionTest}
 * registers the test class as an unremovable additional bean, so the Quarkus class loader
 * loads its own copy of it and the bean would write to a different list than the one the
 * {@code afterUndeployListener} reads. This class is neither a bean nor part of the
 * application root, so it is loaded by the same class loader as the test, exactly like
 * {@link Messages} is for the other tests in this package.
 */
public class ThreadPoolShutdownOrderResults {

    public static final List<String> OBSERVATIONS = new CopyOnWriteArrayList<>();
}
