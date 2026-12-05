package io.quarkus.annotation.processor.documentation.config.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnore;

public interface ConfigItemCollection {

    List<AbstractConfigItem> getItems();

    @JsonIgnore
    default List<ConfigProperty> getProperties() {
        return getItems().stream()
                .filter(i -> i instanceof ConfigProperty)
                .map(ConfigProperty.class::cast)
                .toList();
    }

    @JsonIgnore
    default List<ConfigSection> getSections() {
        return getItems().stream()
                .filter(i -> i instanceof ConfigSection)
                .map(ConfigSection.class::cast)
                .toList();
    }

    @JsonIgnore
    default List<AbstractConfigItem> getNonDeprecatedItems() {
        return getItems().stream()
                .filter(i -> (i instanceof ConfigSection)
                        ? !i.isDeprecated() && !((ConfigSection) i).getNonDeprecatedItems().isEmpty()
                        : !i.isDeprecated())
                .toList();
    }

    @JsonIgnore
    default List<ConfigProperty> getNonDeprecatedProperties() {
        return getItems().stream()
                .filter(i -> i instanceof ConfigProperty && !i.isDeprecated())
                .map(ConfigProperty.class::cast)
                .toList();
    }

    @JsonIgnore
    default List<ConfigSection> getNonDeprecatedSections() {
        return getItems().stream()
                .filter(i -> i instanceof ConfigSection && !i.isDeprecated())
                .map(ConfigSection.class::cast)
                .toList();
    }

    void addItem(AbstractConfigItem item);

    /**
     * Whether the table listing the items of this collection references the Duration note.
     * <p>
     * The table lists all the items of the collection, deprecated ones included,
     * but nested sections only list their non-deprecated items.
     */
    @JsonIgnore
    default boolean needsDurationNote() {
        for (AbstractConfigItem item : getItems()) {
            if (item.hasDurationType()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the table listing the items of this collection references the MemorySize note.
     *
     * @see #needsDurationNote()
     */
    @JsonIgnore
    default boolean needsMemorySizeNote() {
        for (AbstractConfigItem item : getItems()) {
            if (item.hasMemorySizeType()) {
                return true;
            }
        }
        return false;
    }
}
