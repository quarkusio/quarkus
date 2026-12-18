package io.quarkus.it.jpa.discoverable;

import java.io.Serializable;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Objects;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Transient;

import org.hibernate.metamodel.spi.EmbeddableInstantiator;
import org.hibernate.metamodel.spi.ValueAccess;
import org.hibernate.type.descriptor.WrapperOptions;
import org.hibernate.type.descriptor.java.AbstractClassJavaType;
import org.hibernate.type.descriptor.jdbc.JdbcType;
import org.hibernate.type.descriptor.jdbc.JdbcTypeIndicators;
import org.hibernate.usertype.CompositeUserType;
import org.hibernate.usertype.UserType;

/**
 * Domain types and their Hibernate ORM integrations, registered through discoverable annotations
 * placed on non-entity classes (see {@link DiscoverableHolders}).
 * <p>
 * Every integration marks the values it handles (prefix, flag),
 * so that tests can check it was actually used.
 */
public final class DiscoverableTypes {

    private DiscoverableTypes() {
    }

    // --- @ConverterRegistration

    public record Sku(String value) {
    }

    // Deliberately NOT annotated with @Converter: only registered through @ConverterRegistration
    public static class SkuConverter implements AttributeConverter<Sku, String> {
        @Override
        public String convertToDatabaseColumn(Sku attribute) {
            return attribute == null ? null : "sku:" + attribute.value();
        }

        @Override
        public Sku convertToEntityAttribute(String dbData) {
            return dbData == null ? null : new Sku(dbData.substring("sku:".length()));
        }
    }

    // --- @JavaTypeRegistration

    public record Isbn(String value) {
    }

    public static class IsbnJavaType extends AbstractClassJavaType<Isbn> {
        public IsbnJavaType() {
            super(Isbn.class);
        }

        @Override
        public JdbcType getRecommendedJdbcType(JdbcTypeIndicators indicators) {
            return indicators.getJdbcType(Types.VARCHAR);
        }

        @Override
        public Isbn fromString(CharSequence string) {
            return new Isbn(string.toString());
        }

        @Override
        public <X> X unwrap(Isbn value, Class<X> type, WrapperOptions options) {
            if (value == null) {
                return null;
            }
            if (type.isAssignableFrom(String.class)) {
                return type.cast("isbn:" + value.value());
            }
            throw unknownUnwrap(type);
        }

        @Override
        public <X> Isbn wrap(X value, WrapperOptions options) {
            if (value == null) {
                return null;
            }
            if (value instanceof String string) {
                return new Isbn(string.substring("isbn:".length()));
            }
            throw unknownWrap(value.getClass());
        }
    }

    // --- @TypeRegistration

    public record Barcode(String value) {
    }

    public static class BarcodeUserType implements UserType<Barcode> {
        @Override
        public int getSqlType() {
            return Types.VARCHAR;
        }

        @Override
        public Class<Barcode> returnedClass() {
            return Barcode.class;
        }

        @Override
        public Barcode nullSafeGet(ResultSet rs, int position, WrapperOptions options) throws SQLException {
            String string = rs.getString(position);
            return string == null ? null : new Barcode(string.substring("barcode:".length()));
        }

        @Override
        public void nullSafeSet(PreparedStatement st, Barcode value, int index, WrapperOptions options)
                throws SQLException {
            if (value == null) {
                st.setNull(index, Types.VARCHAR);
            } else {
                st.setString(index, "barcode:" + value.value());
            }
        }

        @Override
        public Barcode deepCopy(Barcode value) {
            return value; // immutable
        }

        @Override
        public boolean isMutable() {
            return false;
        }
    }

    // --- @CompositeTypeRegistration

    public record Range(int from, int to) {
    }

    public static class RangeUserType implements CompositeUserType<Range> {

        /**
         * Hibernate ORM orders the properties alphabetically: index 0 is {@code rangeFrom}, index 1 is {@code rangeTo}.
         */
        public static class RangeMapper {
            int rangeFrom;
            int rangeTo;
        }

        @Override
        public Object getPropertyValue(Range component, int property) {
            return switch (property) {
                case 0 -> component.from();
                case 1 -> component.to();
                default -> throw new IllegalArgumentException("Unknown property: " + property);
            };
        }

        @Override
        public Range instantiate(ValueAccess values) {
            Integer from = values.getValue(0, Integer.class);
            Integer to = values.getValue(1, Integer.class);
            return from == null || to == null ? null : new Range(from, to);
        }

        @Override
        public Class<?> embeddable() {
            return RangeMapper.class;
        }

        @Override
        public Class<Range> returnedClass() {
            return Range.class;
        }

        @Override
        public boolean equals(Range x, Range y) {
            return Objects.equals(x, y);
        }

        @Override
        public int hashCode(Range x) {
            return Objects.hashCode(x);
        }

        @Override
        public Range deepCopy(Range value) {
            return value; // immutable
        }

        @Override
        public boolean isMutable() {
            return false;
        }

        @Override
        public Serializable disassemble(Range value) {
            return value == null ? null : new int[] { value.from(), value.to() };
        }

        @Override
        public Range assemble(Serializable cached, Object owner) {
            if (cached == null) {
                return null;
            }
            int[] pair = (int[]) cached;
            return new Range(pair[0], pair[1]);
        }

        @Override
        public Range replace(Range detached, Range managed, Object owner) {
            return detached;
        }
    }

    // --- @EmbeddableInstantiatorRegistration

    // Hibernate ORM orders embeddable properties alphabetically: height (index 0), width (index 1)
    @Embeddable
    public static class Dimensions {
        public int height;
        public int width;
        @Transient
        public boolean createdByCustomInstantiator;

        protected Dimensions() {
        }

        public Dimensions(int height, int width, boolean createdByCustomInstantiator) {
            this.height = height;
            this.width = width;
            this.createdByCustomInstantiator = createdByCustomInstantiator;
        }
    }

    public static class DimensionsInstantiator implements EmbeddableInstantiator {
        @Override
        public Object instantiate(ValueAccess valueAccess) {
            return new Dimensions(valueAccess.getValue(0, Integer.class), valueAccess.getValue(1, Integer.class), true);
        }

        @Override
        public boolean isInstance(Object object) {
            return object instanceof Dimensions;
        }

        @Override
        public boolean isSameClass(Object object) {
            return object.getClass() == Dimensions.class;
        }
    }
}
