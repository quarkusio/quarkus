package io.quarkus.flyway.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.builder.Version;
import io.quarkus.maven.dependency.Dependency;
import io.quarkus.test.QuarkusProdModeTest;

/**
 * A failed migration must end the application with a non-zero exit code when
 * {@code quarkus.init-and-exit} is set. A migration job (Kubernetes Job, Cloud Run job,
 * CI step) is stopped by its exit code, so reporting a clean stop would let the next
 * version deploy on a schema that was never migrated.
 *
 * @see <a href="https://github.com/quarkusio/quarkus/issues/59589">quarkus#59589</a>
 */
public class FlywayInitAndExitFailedMigrationTest {

    @RegisterExtension
    static final QuarkusProdModeTest config = new QuarkusProdModeTest()
            .withApplicationRoot(jar -> jar
                    .addAsResource(new StringAsset("SELECT * FROM does_not_exist;\n"),
                            "db/migration/V1.0.0__fails.sql"))
            .setForcedDependencies(List.of(
                    Dependency.of("io.quarkus", "quarkus-jdbc-h2-deployment", Version.getVersion()),
                    // Nothing here uses fault tolerance. It is present only because the extensions on the
                    // classpath decide the shape of the startup service graph, and this set is one that puts
                    // the init-and-exit service ahead of the migration -- the order that exposed the bug.
                    Dependency.of("io.quarkus", "quarkus-smallrye-fault-tolerance-deployment", Version.getVersion())))
            .setApplicationName("flyway-init-and-exit")
            .setApplicationVersion("0.1-SNAPSHOT")
            .overrideConfigKey("quarkus.datasource.db-kind", "h2")
            .overrideConfigKey("quarkus.datasource.jdbc.url",
                    "jdbc:h2:mem:test-flyway-init-and-exit;DB_CLOSE_DELAY=-1")
            .overrideConfigKey("quarkus.flyway.migrate-at-start", "true")
            .overrideConfigKey("quarkus.init-and-exit", "true")
            .setExpectExit(true)
            .setRun(true);

    @Test
    @DisplayName("A failed migration under init-and-exit is reported and exits non-zero")
    public void failedMigrationIsReportedAndExitsNonZero() {
        // the failure must be reported, not silently swallowed by the init-and-exit signal
        assertThat(config.getStartupConsoleOutput()).contains("Failed to start application");
        assertThat(config.getExitCode()).isNotZero();
    }
}
