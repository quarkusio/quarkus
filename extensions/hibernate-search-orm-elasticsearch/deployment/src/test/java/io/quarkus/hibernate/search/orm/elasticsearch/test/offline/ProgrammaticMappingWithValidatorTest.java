package io.quarkus.hibernate.search.orm.elasticsearch.test.offline;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.hibernate.search.mapper.orm.entity.SearchIndexedEntity;
import org.hibernate.search.mapper.orm.mapping.SearchMapping;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.arc.Arc;
import io.quarkus.builder.Version;
import io.quarkus.hibernate.search.orm.elasticsearch.SearchExtension;
import io.quarkus.maven.dependency.Dependency;
import io.quarkus.test.QuarkusExtensionTest;

public class ProgrammaticMappingWithValidatorTest {

    @RegisterExtension
    static final QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .setForcedDependencies(List.of(
                    Dependency.of("io.quarkus", "quarkus-hibernate-validator", Version.getVersion())))
            .withApplicationRoot(jar -> jar
                    .addClasses(ProgrammaticallyMappedEntity.class, ProgrammaticMappingConfigurer.class,
                            MappingConfigurer.class)
                    .addAsResource("application-start-offline.properties", "application.properties"));

    @Test
    void cdiConfigurerEnablesSearchWithValidatorInstalled() {
        SearchMapping mapping = Arc.container().instance(SearchMapping.class).get();
        assertThat(mapping).as("SearchMapping for an entity mapped programmatically").isNotNull();
        assertThat(mapping.allIndexedEntities())
                .hasSize(1)
                .element(0)
                .returns(ProgrammaticallyMappedEntity.class, SearchIndexedEntity::javaClass);
    }

    @SearchExtension
    static class MappingConfigurer extends ProgrammaticMappingConfigurer {
    }
}
