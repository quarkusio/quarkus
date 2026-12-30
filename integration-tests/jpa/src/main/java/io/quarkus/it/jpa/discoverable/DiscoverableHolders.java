package io.quarkus.it.jpa.discoverable;

import static java.lang.annotation.ElementType.TYPE;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import jakarta.persistence.NamedQuery;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.spi.Discoverable;

import org.hibernate.annotations.CompositeTypeRegistration;
import org.hibernate.annotations.ConverterRegistration;
import org.hibernate.annotations.EmbeddableInstantiatorRegistration;
import org.hibernate.annotations.FilterDef;
import org.hibernate.annotations.JavaTypeRegistration;
import org.hibernate.annotations.ParamDef;
import org.hibernate.annotations.TypeRegistration;

/**
 * Non-entity classes bearing discoverable annotations (Jakarta Persistence 4 {@code @Discoverable}):
 * they must be passed to Hibernate ORM for the metadata they declare to be taken into account.
 * <p>
 * Each holder bears exactly one discoverable annotation.
 */
public final class DiscoverableHolders {

    public static final String NAMED_QUERY = "DiscoverableHolders.itemsByTitle";
    public static final String SEQUENCE_GENERATOR = "DiscoverableHolders.itemSequence";
    public static final int SEQUENCE_INITIAL_VALUE = 5000;
    public static final String CUSTOM_ANNOTATION_FILTER = "DiscoverableHolders.itemsByTitleFilter";

    private DiscoverableHolders() {
    }

    @NamedQuery(name = NAMED_QUERY, query = "select i from DiscoverableItem i where i.title = :title")
    public static class NamedQueryHolder {
    }

    @SequenceGenerator(name = SEQUENCE_GENERATOR, sequenceName = "discoverable_item_seq", initialValue = SEQUENCE_INITIAL_VALUE, allocationSize = 1)
    public static class SequenceGeneratorHolder {
    }

    @ConverterRegistration(converter = DiscoverableTypes.SkuConverter.class, domainType = DiscoverableTypes.Sku.class)
    public static class ConverterRegistrationHolder {
    }

    @JavaTypeRegistration(javaType = DiscoverableTypes.Isbn.class, descriptorClass = DiscoverableTypes.IsbnJavaType.class)
    public static class JavaTypeRegistrationHolder {
    }

    @TypeRegistration(basicClass = DiscoverableTypes.Barcode.class, userType = DiscoverableTypes.BarcodeUserType.class)
    public static class TypeRegistrationHolder {
    }

    @CompositeTypeRegistration(embeddableClass = DiscoverableTypes.Range.class, userType = DiscoverableTypes.RangeUserType.class)
    public static class CompositeTypeRegistrationHolder {
    }

    @EmbeddableInstantiatorRegistration(embeddableClass = DiscoverableTypes.Dimensions.class, instantiator = DiscoverableTypes.DimensionsInstantiator.class)
    public static class EmbeddableInstantiatorRegistrationHolder {
    }

    /**
     * A user-defined discoverable annotation.
     */
    @Discoverable
    @Retention(RUNTIME)
    @Target(TYPE)
    public @interface CustomDiscoverable {
    }

    // @FilterDef is NOT discoverable: this holder can only be discovered through @CustomDiscoverable
    @CustomDiscoverable
    @FilterDef(name = CUSTOM_ANNOTATION_FILTER, defaultCondition = "title = :title", parameters = @ParamDef(name = "title", type = String.class))
    public static class CustomDiscoverableHolder {
    }
}
