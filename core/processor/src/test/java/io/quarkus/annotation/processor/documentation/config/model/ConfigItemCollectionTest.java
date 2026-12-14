package io.quarkus.annotation.processor.documentation.config.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.quarkus.annotation.processor.documentation.config.model.ConfigProperty.PropertyPath;
import io.quarkus.annotation.processor.documentation.config.model.ConfigSection.SectionPath;
import io.quarkus.annotation.processor.documentation.config.util.Types;

class ConfigItemCollectionTest {

    private static final Deprecation DEPRECATED = new Deprecation(null, null);

    @Test
    void deprecatedTopLevelPropertiesNeedTheNotes() {
        ConfigRoot configRoot = new ConfigRoot(null, "quarkus.test", null, null);
        configRoot.addItem(property("quarkus.test.timeout", Duration.class.getName(), DEPRECATED));
        configRoot.addItem(property("quarkus.test.buffer-size", Types.MEMORY_SIZE_TYPE, DEPRECATED));

        assertThat(configRoot.needsDurationNote()).isTrue();
        assertThat(configRoot.needsMemorySizeNote()).isTrue();
    }

    @Test
    void deprecatedPropertiesOfNestedSectionsDoNotNeedTheNotes() {
        ConfigSection configSection = section("quarkus.test.section");
        configSection.addItem(property("quarkus.test.section.timeout", Duration.class.getName(), DEPRECATED));
        configSection.addItem(property("quarkus.test.section.buffer-size", Types.MEMORY_SIZE_TYPE, DEPRECATED));
        ConfigRoot configRoot = new ConfigRoot(null, "quarkus.test", null, null);
        configRoot.addItem(configSection);

        assertThat(configRoot.needsDurationNote()).isFalse();
        assertThat(configRoot.needsMemorySizeNote()).isFalse();
    }

    @Test
    void deprecatedPropertiesOfAGeneratedSectionNeedTheNotes() {
        ConfigSection configSection = section("quarkus.test.section");
        configSection.addItem(property("quarkus.test.section.timeout", Duration.class.getName(), DEPRECATED));
        configSection.addItem(property("quarkus.test.section.buffer-size", Types.MEMORY_SIZE_TYPE, DEPRECATED));

        assertThat(configSection.needsDurationNote()).isTrue();
        assertThat(configSection.needsMemorySizeNote()).isTrue();
    }

    private static ConfigProperty property(String path, String type, Deprecation deprecation) {
        return new ConfigProperty(ConfigPhase.RUN_TIME, "org.acme.Config", path, SourceElementType.METHOD,
                new PropertyPath(path, path.toUpperCase().replace('.', '_').replace('-', '_')), List.of(), type, null,
                false, false, false, false, null, false, false, false, false, null, null, false, null, deprecation);
    }

    private static ConfigSection section(String path) {
        return new ConfigSection("org.acme.Config", path, SourceElementType.METHOD, new SectionPath(path),
                "org.acme.Section", 1, true, null);
    }
}
