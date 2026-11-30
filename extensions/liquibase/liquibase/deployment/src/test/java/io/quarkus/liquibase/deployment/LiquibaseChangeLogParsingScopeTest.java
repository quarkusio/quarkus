package io.quarkus.liquibase.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.quarkus.agroal.spi.JdbcDataSourceBuildItem;
import io.quarkus.deployment.builditem.GeneratedResourceBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeImageResourceBuildItem;
import io.quarkus.liquibase.runtime.LiquibaseBuildTimeConfig;
import io.quarkus.liquibase.runtime.LiquibaseDataSourceBuildTimeConfig;
import liquibase.Scope;
import liquibase.changelog.ChangeLogParameters;
import liquibase.changelog.DatabaseChangeLog;
import liquibase.exception.ChangeLogParseException;
import liquibase.parser.ChangeLogParserFactory;
import liquibase.parser.core.xml.XMLChangeLogSAXParser;
import liquibase.resource.ResourceAccessor;

class LiquibaseChangeLogParsingScopeTest {

    /**
     * Liquibase keeps the MDC cleanup entries of a scope in an unsynchronized list keyed by the scope id.
     * Build steps parsing change logs concurrently would corrupt it unless each parse has its own scope.
     */
    @Test
    void changeLogIsParsedInItsOwnScope() throws Exception {
        // A filesystem change log avoids QuarkusClassLoader, which is only available in a real build.
        String root = "logical-path-root.xml";
        Path rootFile = Path.of(Thread.currentThread().getContextClassLoader()
                .getResource("discovery/" + root).toURI());
        LiquibaseDataSourceBuildTimeConfig config = new LiquibaseDataSourceBuildTimeConfig() {
            @Override
            public String changeLog() {
                return "filesystem:" + rootFile;
            }

            @Override
            public Optional<List<String>> searchPath() {
                return Optional.empty();
            }
        };
        LiquibaseBuildTimeConfig buildConfig = () -> Map.of("<default>", config);
        List<String> parsingScopeIds = new ArrayList<>();
        List<GeneratedResourceBuildItem> mappings = new ArrayList<>();
        List<NativeImageResourceBuildItem> mappingResources = new ArrayList<>();

        Scope.child(Map.of(), () -> {
            String inheritedScopeId = Scope.getCurrentScope().getScopeId();
            XMLChangeLogSAXParser parser = new XMLChangeLogSAXParser() {
                @Override
                public int getPriority() {
                    return super.getPriority() + 1;
                }

                @Override
                public boolean supports(String path, ResourceAccessor accessor) {
                    return root.equals(path);
                }

                @Override
                public DatabaseChangeLog parse(String path, ChangeLogParameters parameters, ResourceAccessor accessor)
                        throws ChangeLogParseException {
                    parsingScopeIds.add(Scope.getCurrentScope().getScopeId());
                    return super.parse(path, parameters, accessor);
                }
            };
            ChangeLogParserFactory factory = ChangeLogParserFactory.getInstance();
            factory.register(parser);
            try {
                new LiquibaseProcessor().nativeImageChangeLogResources(buildConfig,
                        List.of(new JdbcDataSourceBuildItem("<default>", "h2", Optional.empty(), false, true, false,
                                true)),
                        mappings::add, mappingResources::add);
            } finally {
                factory.unregister(parser);
            }
            assertThat(parsingScopeIds).singleElement().isNotEqualTo(inheritedScopeId);
            assertThat(Scope.getCurrentScope().getScopeId()).isEqualTo(inheritedScopeId);
        });

        assertThat(mappings).singleElement().satisfies(mapping -> assertThat(
                new String(mapping.getData(), StandardCharsets.UTF_8))
                .contains("db/changelog/db.changelog-1.0.0.xml=included-with-logical.xml"));
        // one item for the resources referenced by the change log, one for the mapping resource
        assertThat(mappingResources).hasSize(2);
    }
}
