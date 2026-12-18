package io.quarkus.hibernate.reactive.discoverable;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.NamedQuery;
import jakarta.persistence.Table;

import org.hibernate.reactive.mutiny.Mutiny;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.vertx.RunOnVertxContext;
import io.quarkus.test.vertx.UniAsserter;

/**
 * Smoke test: a non-entity class bearing a discoverable annotation (Jakarta Persistence 4 {@code @Discoverable})
 * must be passed to Hibernate Reactive, just like it is passed to Hibernate ORM.
 * <p>
 * Exhaustive tests for every discoverable annotation live in the Hibernate ORM extension.
 */
public class DiscoverableNamedQueryTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(Book.class, BookQueries.class))
            .withConfigurationResource("application.properties");

    @Inject
    Mutiny.SessionFactory sessionFactory;

    @Test
    @RunOnVertxContext
    public void namedQueryOnNonEntityClass(UniAsserter asserter) {
        asserter.assertThat(
                () -> sessionFactory.withTransaction(session -> {
                    Book book = new Book();
                    book.title = "discoverable";
                    return session.persist(book)
                            .chain(session::flush)
                            .chain(() -> session.createNamedQuery(BookQueries.BY_TITLE, Book.class)
                                    .setParameter("title", "discoverable")
                                    .getResultList());
                }),
                books -> assertThat(books).extracting(b -> b.title).containsExactly("discoverable"));
    }

    @NamedQuery(name = BookQueries.BY_TITLE, query = "select b from DiscoverableBook b where b.title = :title")
    public static class BookQueries {
        public static final String BY_TITLE = "BookQueries.byTitle";
    }

    @Entity(name = "DiscoverableBook")
    @Table(name = "DiscoverableBook_for_DiscoverableNamedQueryTest")
    public static class Book {
        @Id
        @GeneratedValue
        public Long id;

        public String title;
    }
}
