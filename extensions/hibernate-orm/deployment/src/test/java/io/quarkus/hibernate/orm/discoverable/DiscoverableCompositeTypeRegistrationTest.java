package io.quarkus.hibernate.orm.discoverable;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.Serializable;
import java.util.Objects;

import jakarta.inject.Inject;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.transaction.Transactional;

import org.hibernate.annotations.CompositeTypeRegistration;
import org.hibernate.metamodel.spi.ValueAccess;
import org.hibernate.usertype.CompositeUserType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * Tests that non-entity classes bearing {@code @CompositeTypeRegistration}/{@code @CompositeTypeRegistrations}
 * (discoverable annotations) are passed to Hibernate ORM, so that the registered composite user types are used.
 * <p>
 * The domain types ({@link Range}, ...) are not annotated with {@code @Embeddable}
 * and the attributes are not annotated with {@code @Embedded}:
 * they can only be mapped through the registration.
 */
public class DiscoverableCompositeTypeRegistrationTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(RangeEntity.class, SpanEntity.class, WindowEntity.class,
                            Range.class, Span.class, Window.class,
                            IntPairUserType.class, IntPairUserType.IntPairMapper.class,
                            RangeUserType.class, SpanUserType.class, WindowUserType.class,
                            CompositeTypeRegistrationHolder.class, CompositeTypeRegistrationsHolder.class));

    @Inject
    EntityManager em;

    @Test
    @Transactional
    public void compositeTypeRegistration() {
        RangeEntity entity = new RangeEntity();
        entity.range = new Range(1, 5);
        em.persist(entity);
        em.flush();
        em.clear();

        assertThat(em.createNativeQuery("select rangeFrom, rangeTo from RangeEntity where id = :id")
                .setParameter("id", entity.id).getSingleResult())
                .isEqualTo(new Object[] { 1, 5 });
        assertThat(em.find(RangeEntity.class, entity.id).range).isEqualTo(new Range(1, 5));
    }

    @Test
    @Transactional
    public void compositeTypeRegistrations() {
        SpanEntity span = new SpanEntity();
        span.span = new Span(2, 6);
        em.persist(span);
        WindowEntity window = new WindowEntity();
        window.window = new Window(3, 7);
        em.persist(window);
        em.flush();
        em.clear();

        assertThat(em.find(SpanEntity.class, span.id).span).isEqualTo(new Span(2, 6));
        assertThat(em.find(WindowEntity.class, window.id).window).isEqualTo(new Window(3, 7));
    }

    @CompositeTypeRegistration(embeddableClass = Range.class, userType = RangeUserType.class)
    public static class CompositeTypeRegistrationHolder {
    }

    // javac stores repeated annotations in the container annotation: @CompositeTypeRegistrations
    @CompositeTypeRegistration(embeddableClass = Span.class, userType = SpanUserType.class)
    @CompositeTypeRegistration(embeddableClass = Window.class, userType = WindowUserType.class)
    public static class CompositeTypeRegistrationsHolder {
    }

    @Entity(name = "RangeEntity")
    public static class RangeEntity {
        @Id
        @GeneratedValue
        public Long id;

        public Range range;
    }

    @Entity(name = "SpanEntity")
    public static class SpanEntity {
        @Id
        @GeneratedValue
        public Long id;

        public Span span;
    }

    @Entity(name = "WindowEntity")
    public static class WindowEntity {
        @Id
        @GeneratedValue
        public Long id;

        public Window window;
    }

    public record Range(int from, int to) {
    }

    public record Span(int from, int to) {
    }

    public record Window(int from, int to) {
    }

    public static class RangeUserType extends IntPairUserType<Range> {
        public RangeUserType() {
            super(Range.class);
        }

        @Override
        protected Range create(int from, int to) {
            return new Range(from, to);
        }

        @Override
        protected int from(Range value) {
            return value.from();
        }

        @Override
        protected int to(Range value) {
            return value.to();
        }
    }

    public static class SpanUserType extends IntPairUserType<Span> {
        public SpanUserType() {
            super(Span.class);
        }

        @Override
        protected Span create(int from, int to) {
            return new Span(from, to);
        }

        @Override
        protected int from(Span value) {
            return value.from();
        }

        @Override
        protected int to(Span value) {
            return value.to();
        }
    }

    public static class WindowUserType extends IntPairUserType<Window> {
        public WindowUserType() {
            super(Window.class);
        }

        @Override
        protected Window create(int from, int to) {
            return new Window(from, to);
        }

        @Override
        protected int from(Window value) {
            return value.from();
        }

        @Override
        protected int to(Window value) {
            return value.to();
        }
    }

    /**
     * A composite user type mapping an immutable pair of ints to two columns: {@code rangeFrom} and {@code rangeTo}.
     */
    public abstract static class IntPairUserType<T> implements CompositeUserType<T> {

        /**
         * Describes the mapping of the composite type.
         * Hibernate ORM orders the properties alphabetically: index 0 is {@code rangeFrom}, index 1 is {@code rangeTo}.
         */
        public static class IntPairMapper {
            int rangeFrom;
            int rangeTo;
        }

        private final Class<T> returnedClass;

        protected IntPairUserType(Class<T> returnedClass) {
            this.returnedClass = returnedClass;
        }

        protected abstract T create(int from, int to);

        protected abstract int from(T value);

        protected abstract int to(T value);

        @Override
        public Object getPropertyValue(T component, int property) {
            return switch (property) {
                case 0 -> from(component);
                case 1 -> to(component);
                default -> throw new IllegalArgumentException("Unknown property: " + property);
            };
        }

        @Override
        public T instantiate(ValueAccess values) {
            Integer from = values.getValue(0, Integer.class);
            Integer to = values.getValue(1, Integer.class);
            return from == null || to == null ? null : create(from, to);
        }

        @Override
        public Class<?> embeddable() {
            return IntPairMapper.class;
        }

        @Override
        public Class<T> returnedClass() {
            return returnedClass;
        }

        @Override
        public boolean equals(T x, T y) {
            return Objects.equals(x, y);
        }

        @Override
        public int hashCode(T x) {
            return Objects.hashCode(x);
        }

        @Override
        public T deepCopy(T value) {
            return value; // immutable
        }

        @Override
        public boolean isMutable() {
            return false;
        }

        @Override
        public Serializable disassemble(T value) {
            return value == null ? null : new int[] { from(value), to(value) };
        }

        @Override
        public T assemble(Serializable cached, Object owner) {
            if (cached == null) {
                return null;
            }
            int[] pair = (int[]) cached;
            return create(pair[0], pair[1]);
        }

        @Override
        public T replace(T detached, T managed, Object owner) {
            return detached;
        }
    }
}
