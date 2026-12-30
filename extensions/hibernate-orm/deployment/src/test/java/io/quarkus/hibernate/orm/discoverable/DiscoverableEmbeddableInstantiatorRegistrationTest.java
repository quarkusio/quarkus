package io.quarkus.hibernate.orm.discoverable;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Transient;
import jakarta.transaction.Transactional;

import org.hibernate.annotations.EmbeddableInstantiatorRegistration;
import org.hibernate.metamodel.spi.EmbeddableInstantiator;
import org.hibernate.metamodel.spi.ValueAccess;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * Tests that non-entity classes bearing
 * {@code @EmbeddableInstantiatorRegistration}/{@code @EmbeddableInstantiatorRegistrations}
 * (discoverable annotations) are passed to Hibernate ORM, so that the registered instantiators are used.
 * <p>
 * The instantiators flag the instances they create, so that tests can tell them apart
 * from instances created through the default no-arg constructor.
 */
public class DiscoverableEmbeddableInstantiatorRegistrationTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(Box.class, Dimensions.class, Position.class, Size.class,
                            DimensionsInstantiator.class, PositionInstantiator.class, SizeInstantiator.class,
                            EmbeddableInstantiatorRegistrationHolder.class,
                            EmbeddableInstantiatorRegistrationsHolder.class));

    @Inject
    EntityManager em;

    @Test
    @Transactional
    public void embeddableInstantiatorRegistration() {
        Box loaded = em.find(Box.class, persistBox());

        assertThat(loaded.dimensions.height).isEqualTo(1);
        assertThat(loaded.dimensions.width).isEqualTo(2);
        assertThat(loaded.dimensions.createdByCustomInstantiator).isTrue();
    }

    @Test
    @Transactional
    public void embeddableInstantiatorRegistrations() {
        Box loaded = em.find(Box.class, persistBox());

        assertThat(loaded.position.posX).isEqualTo(3);
        assertThat(loaded.position.posY).isEqualTo(4);
        assertThat(loaded.position.createdByCustomInstantiator).isTrue();
        assertThat(loaded.size.depth).isEqualTo(5);
        assertThat(loaded.size.span).isEqualTo(6);
        assertThat(loaded.size.createdByCustomInstantiator).isTrue();
    }

    private Long persistBox() {
        Box box = new Box();
        box.dimensions = new Dimensions(1, 2, false);
        box.position = new Position(3, 4, false);
        box.size = new Size(5, 6, false);
        em.persist(box);
        em.flush();
        em.clear();
        return box.id;
    }

    @EmbeddableInstantiatorRegistration(embeddableClass = Dimensions.class, instantiator = DimensionsInstantiator.class)
    public static class EmbeddableInstantiatorRegistrationHolder {
    }

    // javac stores repeated annotations in the container annotation: @EmbeddableInstantiatorRegistrations
    @EmbeddableInstantiatorRegistration(embeddableClass = Position.class, instantiator = PositionInstantiator.class)
    @EmbeddableInstantiatorRegistration(embeddableClass = Size.class, instantiator = SizeInstantiator.class)
    public static class EmbeddableInstantiatorRegistrationsHolder {
    }

    @Entity(name = "Box")
    public static class Box {
        @Id
        @GeneratedValue
        public Long id;

        @Embedded
        public Dimensions dimensions;

        @Embedded
        public Position position;

        @Embedded
        public Size size;
    }

    // Hibernate ORM orders embeddable properties alphabetically: the field names below are chosen
    // so that alphabetical order matches declaration order, which the instantiators rely on.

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

    @Embeddable
    public static class Position {
        public int posX;
        public int posY;
        @Transient
        public boolean createdByCustomInstantiator;

        protected Position() {
        }

        public Position(int posX, int posY, boolean createdByCustomInstantiator) {
            this.posX = posX;
            this.posY = posY;
            this.createdByCustomInstantiator = createdByCustomInstantiator;
        }
    }

    @Embeddable
    public static class Size {
        public int depth;
        public int span;
        @Transient
        public boolean createdByCustomInstantiator;

        protected Size() {
        }

        public Size(int depth, int span, boolean createdByCustomInstantiator) {
            this.depth = depth;
            this.span = span;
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

    public static class PositionInstantiator implements EmbeddableInstantiator {
        @Override
        public Object instantiate(ValueAccess valueAccess) {
            return new Position(valueAccess.getValue(0, Integer.class), valueAccess.getValue(1, Integer.class), true);
        }

        @Override
        public boolean isInstance(Object object) {
            return object instanceof Position;
        }

        @Override
        public boolean isSameClass(Object object) {
            return object.getClass() == Position.class;
        }
    }

    public static class SizeInstantiator implements EmbeddableInstantiator {
        @Override
        public Object instantiate(ValueAccess valueAccess) {
            return new Size(valueAccess.getValue(0, Integer.class), valueAccess.getValue(1, Integer.class), true);
        }

        @Override
        public boolean isInstance(Object object) {
            return object instanceof Size;
        }

        @Override
        public boolean isSameClass(Object object) {
            return object.getClass() == Size.class;
        }
    }
}
