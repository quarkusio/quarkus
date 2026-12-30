package io.quarkus.hibernate.orm.discoverable;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Types;
import java.util.function.Function;

import jakarta.inject.Inject;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.transaction.Transactional;

import org.hibernate.annotations.JavaTypeRegistration;
import org.hibernate.type.descriptor.WrapperOptions;
import org.hibernate.type.descriptor.java.AbstractClassJavaType;
import org.hibernate.type.descriptor.jdbc.JdbcType;
import org.hibernate.type.descriptor.jdbc.JdbcTypeIndicators;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * Tests that non-entity classes bearing {@code @JavaTypeRegistration}/{@code @JavaTypeRegistrations}
 * (discoverable annotations) are passed to Hibernate ORM, so that the registered Java types are used.
 */
public class DiscoverableJavaTypeRegistrationTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(Product.class, Isbn.class, Ean.class, Upc.class,
                            PrefixedStringJavaType.class, IsbnJavaType.class, EanJavaType.class, UpcJavaType.class,
                            JavaTypeRegistrationHolder.class, JavaTypeRegistrationsHolder.class));

    @Inject
    EntityManager em;

    @Test
    @Transactional
    public void javaTypeRegistration() {
        Long id = persistProduct();

        assertThat(em.createNativeQuery("select isbn from Product where id = :id")
                .setParameter("id", id).getSingleResult())
                .isEqualTo("isbn:111");
        assertThat(em.find(Product.class, id).isbn).isEqualTo(new Isbn("111"));
    }

    @Test
    @Transactional
    public void javaTypeRegistrations() {
        Long id = persistProduct();

        assertThat(em.createNativeQuery("select ean from Product where id = :id")
                .setParameter("id", id).getSingleResult())
                .isEqualTo("ean:222");
        assertThat(em.createNativeQuery("select upc from Product where id = :id")
                .setParameter("id", id).getSingleResult())
                .isEqualTo("upc:333");
        Product loaded = em.find(Product.class, id);
        assertThat(loaded.ean).isEqualTo(new Ean("222"));
        assertThat(loaded.upc).isEqualTo(new Upc("333"));
    }

    private Long persistProduct() {
        Product product = new Product();
        product.isbn = new Isbn("111");
        product.ean = new Ean("222");
        product.upc = new Upc("333");
        em.persist(product);
        em.flush();
        em.clear();
        return product.id;
    }

    @JavaTypeRegistration(javaType = Isbn.class, descriptorClass = IsbnJavaType.class)
    public static class JavaTypeRegistrationHolder {
    }

    // javac stores repeated annotations in the container annotation: @JavaTypeRegistrations
    @JavaTypeRegistration(javaType = Ean.class, descriptorClass = EanJavaType.class)
    @JavaTypeRegistration(javaType = Upc.class, descriptorClass = UpcJavaType.class)
    public static class JavaTypeRegistrationsHolder {
    }

    @Entity(name = "Product")
    public static class Product {
        @Id
        @GeneratedValue
        public Long id;

        public Isbn isbn;

        public Ean ean;

        public Upc upc;
    }

    public record Isbn(String value) {
    }

    public record Ean(String value) {
    }

    public record Upc(String value) {
    }

    public static class IsbnJavaType extends PrefixedStringJavaType<Isbn> {
        public IsbnJavaType() {
            super(Isbn.class, "isbn:", Isbn::new, Isbn::value);
        }
    }

    public static class EanJavaType extends PrefixedStringJavaType<Ean> {
        public EanJavaType() {
            super(Ean.class, "ean:", Ean::new, Ean::value);
        }
    }

    public static class UpcJavaType extends PrefixedStringJavaType<Upc> {
        public UpcJavaType() {
            super(Upc.class, "upc:", Upc::new, Upc::value);
        }
    }

    /**
     * Stores values as a prefixed string, so that tests can check the Java type was actually used.
     */
    public abstract static class PrefixedStringJavaType<T> extends AbstractClassJavaType<T> {
        private final String prefix;
        private final transient Function<String, T> factory;
        private final transient Function<T, String> accessor;

        protected PrefixedStringJavaType(Class<T> type, String prefix, Function<String, T> factory,
                Function<T, String> accessor) {
            super(type);
            this.prefix = prefix;
            this.factory = factory;
            this.accessor = accessor;
        }

        @Override
        public JdbcType getRecommendedJdbcType(JdbcTypeIndicators indicators) {
            return indicators.getJdbcType(Types.VARCHAR);
        }

        @Override
        public T fromString(CharSequence string) {
            return factory.apply(string.toString());
        }

        @Override
        public <X> X unwrap(T value, Class<X> type, WrapperOptions options) {
            if (value == null) {
                return null;
            }
            if (type.isAssignableFrom(String.class)) {
                return type.cast(prefix + accessor.apply(value));
            }
            throw unknownUnwrap(type);
        }

        @Override
        public <X> T wrap(X value, WrapperOptions options) {
            if (value == null) {
                return null;
            }
            if (value instanceof String string) {
                return factory.apply(string.substring(prefix.length()));
            }
            throw unknownWrap(value.getClass());
        }
    }
}
