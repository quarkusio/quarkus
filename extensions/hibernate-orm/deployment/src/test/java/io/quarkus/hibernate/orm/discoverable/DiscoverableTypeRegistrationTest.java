package io.quarkus.hibernate.orm.discoverable;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.function.Function;

import jakarta.inject.Inject;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.transaction.Transactional;

import org.hibernate.annotations.TypeRegistration;
import org.hibernate.type.descriptor.WrapperOptions;
import org.hibernate.usertype.UserType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * Tests that non-entity classes bearing {@code @TypeRegistration}/{@code @TypeRegistrations}
 * (discoverable annotations) are passed to Hibernate ORM, so that the registered user types are used.
 */
public class DiscoverableTypeRegistrationTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(Parcel.class, Barcode.class, TrackingNumber.class, Label.class,
                            PrefixedStringUserType.class, BarcodeUserType.class, TrackingNumberUserType.class,
                            LabelUserType.class,
                            TypeRegistrationHolder.class, TypeRegistrationsHolder.class));

    @Inject
    EntityManager em;

    @Test
    @Transactional
    public void typeRegistration() {
        Long id = persistParcel();

        assertThat(em.createNativeQuery("select barcode from Parcel where id = :id")
                .setParameter("id", id).getSingleResult())
                .isEqualTo("barcode:111");
        assertThat(em.find(Parcel.class, id).barcode).isEqualTo(new Barcode("111"));
    }

    @Test
    @Transactional
    public void typeRegistrations() {
        Long id = persistParcel();

        assertThat(em.createNativeQuery("select trackingNumber from Parcel where id = :id")
                .setParameter("id", id).getSingleResult())
                .isEqualTo("tracking:222");
        assertThat(em.createNativeQuery("select label from Parcel where id = :id")
                .setParameter("id", id).getSingleResult())
                .isEqualTo("label:333");
        Parcel loaded = em.find(Parcel.class, id);
        assertThat(loaded.trackingNumber).isEqualTo(new TrackingNumber("222"));
        assertThat(loaded.label).isEqualTo(new Label("333"));
    }

    private Long persistParcel() {
        Parcel parcel = new Parcel();
        parcel.barcode = new Barcode("111");
        parcel.trackingNumber = new TrackingNumber("222");
        parcel.label = new Label("333");
        em.persist(parcel);
        em.flush();
        em.clear();
        return parcel.id;
    }

    @TypeRegistration(basicClass = Barcode.class, userType = BarcodeUserType.class)
    public static class TypeRegistrationHolder {
    }

    // javac stores repeated annotations in the container annotation: @TypeRegistrations
    @TypeRegistration(basicClass = TrackingNumber.class, userType = TrackingNumberUserType.class)
    @TypeRegistration(basicClass = Label.class, userType = LabelUserType.class)
    public static class TypeRegistrationsHolder {
    }

    @Entity(name = "Parcel")
    public static class Parcel {
        @Id
        @GeneratedValue
        public Long id;

        public Barcode barcode;

        public TrackingNumber trackingNumber;

        public Label label;
    }

    public record Barcode(String value) {
    }

    public record TrackingNumber(String value) {
    }

    public record Label(String value) {
    }

    public static class BarcodeUserType extends PrefixedStringUserType<Barcode> {
        public BarcodeUserType() {
            super(Barcode.class, "barcode:", Barcode::new, Barcode::value);
        }
    }

    public static class TrackingNumberUserType extends PrefixedStringUserType<TrackingNumber> {
        public TrackingNumberUserType() {
            super(TrackingNumber.class, "tracking:", TrackingNumber::new, TrackingNumber::value);
        }
    }

    public static class LabelUserType extends PrefixedStringUserType<Label> {
        public LabelUserType() {
            super(Label.class, "label:", Label::new, Label::value);
        }
    }

    /**
     * Stores values as a prefixed string, so that tests can check the user type was actually used.
     */
    public abstract static class PrefixedStringUserType<T> implements UserType<T> {
        private final Class<T> returnedClass;
        private final String prefix;
        private final Function<String, T> factory;
        private final Function<T, String> accessor;

        protected PrefixedStringUserType(Class<T> returnedClass, String prefix, Function<String, T> factory,
                Function<T, String> accessor) {
            this.returnedClass = returnedClass;
            this.prefix = prefix;
            this.factory = factory;
            this.accessor = accessor;
        }

        @Override
        public int getSqlType() {
            return Types.VARCHAR;
        }

        @Override
        public Class<T> returnedClass() {
            return returnedClass;
        }

        @Override
        public T nullSafeGet(ResultSet rs, int position, WrapperOptions options) throws SQLException {
            String string = rs.getString(position);
            return string == null ? null : factory.apply(string.substring(prefix.length()));
        }

        @Override
        public void nullSafeSet(PreparedStatement st, T value, int index, WrapperOptions options) throws SQLException {
            if (value == null) {
                st.setNull(index, Types.VARCHAR);
            } else {
                st.setString(index, prefix + accessor.apply(value));
            }
        }

        @Override
        public T deepCopy(T value) {
            return value; // immutable
        }

        @Override
        public boolean isMutable() {
            return false;
        }
    }
}
