package io.quarkus.hibernate.orm.discoverable;

import static java.lang.annotation.ElementType.TYPE;
import static java.lang.annotation.RetentionPolicy.RUNTIME;
import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import jakarta.inject.Inject;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.spi.Discoverable;

import org.hibernate.SessionFactory;
import org.hibernate.annotations.FilterDef;
import org.hibernate.annotations.ParamDef;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * Tests that classes bearing a user-defined discoverable annotation
 * (an annotation meta-annotated with Jakarta Persistence 4 {@code @Discoverable}) are passed to Hibernate ORM.
 * <p>
 * The holder's mapping annotation, {@code @FilterDef}, is NOT discoverable,
 * so the holder can only be discovered through the user-defined annotation.
 */
public class DiscoverableCustomAnnotationTest {

    private static final String DISCOVERED_FILTER = "DiscoverableCustomAnnotationTest.byTitle";
    private static final String NOT_DISCOVERED_FILTER = "DiscoverableCustomAnnotationTest.notDiscovered";

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(Book.class, ReportingModel.class, ReportingFilters.class,
                            NonDiscoverableFilters.class));

    @Inject
    SessionFactory sessionFactory;

    @Test
    public void customDiscoverableAnnotation() {
        assertThat(sessionFactory.getDefinedFilterNames()).contains(DISCOVERED_FILTER);
    }

    @Test
    public void nonDiscoverableAnnotationOnly() {
        // A class bearing only non-discoverable annotations is not part of the persistence unit
        assertThat(sessionFactory.getDefinedFilterNames()).doesNotContain(NOT_DISCOVERED_FILTER);
    }

    @Discoverable
    @Retention(RUNTIME)
    @Target(TYPE)
    public @interface ReportingModel {
    }

    @ReportingModel
    @FilterDef(name = DISCOVERED_FILTER, defaultCondition = "title = :title", parameters = @ParamDef(name = "title", type = String.class))
    public static class ReportingFilters {
    }

    @FilterDef(name = NOT_DISCOVERED_FILTER, defaultCondition = "title = :title", parameters = @ParamDef(name = "title", type = String.class))
    public static class NonDiscoverableFilters {
    }

    @Entity(name = "Book")
    public static class Book {
        @Id
        @GeneratedValue
        public Long id;

        public String title;
    }
}
