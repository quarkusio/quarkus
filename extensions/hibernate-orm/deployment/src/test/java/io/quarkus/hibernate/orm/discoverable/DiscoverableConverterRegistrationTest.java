package io.quarkus.hibernate.orm.discoverable;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.function.Function;

import jakarta.inject.Inject;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.transaction.Transactional;

import org.hibernate.annotations.ConverterRegistration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * Tests that non-entity classes bearing {@code @ConverterRegistration}/{@code @ConverterRegistrations}
 * (discoverable annotations) are passed to Hibernate ORM, so that the registered converters are auto-applied.
 * <p>
 * The converters are deliberately NOT annotated with {@code @Converter},
 * so that they can only be applied through the registration.
 */
public class DiscoverableConverterRegistrationTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(Item.class, Sku.class, Lot.class, Batch.class,
                            PrefixingConverter.class, SkuConverter.class, LotConverter.class, BatchConverter.class,
                            ConverterRegistrationHolder.class, ConverterRegistrationsHolder.class));

    @Inject
    EntityManager em;

    @Test
    @Transactional
    public void converterRegistration() {
        Long id = persistItem();

        assertThat(em.createNativeQuery("select sku from Item where id = :id")
                .setParameter("id", id).getSingleResult())
                .isEqualTo("sku:111");
        assertThat(em.find(Item.class, id).sku).isEqualTo(new Sku("111"));
    }

    @Test
    @Transactional
    public void converterRegistrations() {
        Long id = persistItem();

        assertThat(em.createNativeQuery("select lot from Item where id = :id")
                .setParameter("id", id).getSingleResult())
                .isEqualTo("lot:222");
        assertThat(em.createNativeQuery("select batch from Item where id = :id")
                .setParameter("id", id).getSingleResult())
                .isEqualTo("batch:333");
        Item loaded = em.find(Item.class, id);
        assertThat(loaded.lot).isEqualTo(new Lot("222"));
        assertThat(loaded.batch).isEqualTo(new Batch("333"));
    }

    private Long persistItem() {
        Item item = new Item();
        item.sku = new Sku("111");
        item.lot = new Lot("222");
        item.batch = new Batch("333");
        em.persist(item);
        em.flush();
        em.clear();
        return item.id;
    }

    @ConverterRegistration(converter = SkuConverter.class, domainType = Sku.class)
    public static class ConverterRegistrationHolder {
    }

    // javac stores repeated annotations in the container annotation: @ConverterRegistrations
    @ConverterRegistration(converter = LotConverter.class, domainType = Lot.class)
    @ConverterRegistration(converter = BatchConverter.class, domainType = Batch.class)
    public static class ConverterRegistrationsHolder {
    }

    @Entity(name = "Item")
    public static class Item {
        @Id
        @GeneratedValue
        public Long id;

        public Sku sku;

        public Lot lot;

        public Batch batch;
    }

    public record Sku(String value) {
    }

    public record Lot(String value) {
    }

    public record Batch(String value) {
    }

    public static class SkuConverter extends PrefixingConverter<Sku> {
        public SkuConverter() {
            super("sku:", Sku::new, Sku::value);
        }
    }

    public static class LotConverter extends PrefixingConverter<Lot> {
        public LotConverter() {
            super("lot:", Lot::new, Lot::value);
        }
    }

    public static class BatchConverter extends PrefixingConverter<Batch> {
        public BatchConverter() {
            super("batch:", Batch::new, Batch::value);
        }
    }

    /**
     * Stores values as a prefixed string, so that tests can check the converter was actually applied.
     */
    public abstract static class PrefixingConverter<T> implements AttributeConverter<T, String> {
        private final String prefix;
        private final Function<String, T> factory;
        private final Function<T, String> accessor;

        protected PrefixingConverter(String prefix, Function<String, T> factory, Function<T, String> accessor) {
            this.prefix = prefix;
            this.factory = factory;
            this.accessor = accessor;
        }

        @Override
        public String convertToDatabaseColumn(T attribute) {
            return attribute == null ? null : prefix + accessor.apply(attribute);
        }

        @Override
        public T convertToEntityAttribute(String dbData) {
            return dbData == null ? null : factory.apply(dbData.substring(prefix.length()));
        }
    }
}
