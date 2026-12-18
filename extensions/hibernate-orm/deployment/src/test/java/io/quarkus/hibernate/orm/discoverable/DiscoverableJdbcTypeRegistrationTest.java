package io.quarkus.hibernate.orm.discoverable;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Types;

import jakarta.inject.Inject;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;

import org.hibernate.SessionFactory;
import org.hibernate.annotations.JdbcTypeRegistration;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.type.descriptor.jdbc.VarcharJdbcType;
import org.hibernate.type.descriptor.jdbc.spi.JdbcTypeRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * Tests that non-entity classes bearing {@code @JdbcTypeRegistration}/{@code @JdbcTypeRegistrations}
 * (discoverable annotations) are passed to Hibernate ORM, so that the JDBC types get registered.
 */
public class DiscoverableJdbcTypeRegistrationTest {

    private static final int FIRST_CUSTOM_CODE = 20_001;
    private static final int SECOND_CUSTOM_CODE = 20_002;

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(Note.class,
                            CustomVarcharJdbcType.class, FirstCustomJdbcType.class, SecondCustomJdbcType.class,
                            JdbcTypeRegistrationHolder.class, JdbcTypeRegistrationsHolder.class));

    @Inject
    SessionFactory sessionFactory;

    @Test
    public void jdbcTypeRegistration() {
        // Without a registration code, the JDBC type is registered for its default SQL type code (VARCHAR),
        // overriding the built-in one.
        assertThat(jdbcTypeRegistry().getDescriptor(Types.VARCHAR)).isInstanceOf(CustomVarcharJdbcType.class);
    }

    @Test
    public void jdbcTypeRegistrations() {
        assertThat(jdbcTypeRegistry().findDescriptor(FIRST_CUSTOM_CODE)).isInstanceOf(FirstCustomJdbcType.class);
        assertThat(jdbcTypeRegistry().findDescriptor(SECOND_CUSTOM_CODE)).isInstanceOf(SecondCustomJdbcType.class);
    }

    private JdbcTypeRegistry jdbcTypeRegistry() {
        return sessionFactory.unwrap(SessionFactoryImplementor.class).getTypeConfiguration().getJdbcTypeRegistry();
    }

    @JdbcTypeRegistration(CustomVarcharJdbcType.class)
    public static class JdbcTypeRegistrationHolder {
    }

    // javac stores repeated annotations in the container annotation: @JdbcTypeRegistrations
    @JdbcTypeRegistration(value = FirstCustomJdbcType.class, registrationCode = FIRST_CUSTOM_CODE)
    @JdbcTypeRegistration(value = SecondCustomJdbcType.class, registrationCode = SECOND_CUSTOM_CODE)
    public static class JdbcTypeRegistrationsHolder {
    }

    @Entity(name = "Note")
    public static class Note {
        @Id
        @GeneratedValue
        public Long id;

        public String text;
    }

    public static class CustomVarcharJdbcType extends VarcharJdbcType {
    }

    public static class FirstCustomJdbcType extends VarcharJdbcType {
    }

    public static class SecondCustomJdbcType extends VarcharJdbcType {
    }
}
