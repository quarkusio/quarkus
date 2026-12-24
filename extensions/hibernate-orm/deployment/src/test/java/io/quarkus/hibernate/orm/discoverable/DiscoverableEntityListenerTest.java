package io.quarkus.hibernate.orm.discoverable;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListener;
import jakarta.persistence.EntityManager;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.transaction.Transactional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * Tests that classes bearing {@code @EntityListener} (a discoverable annotation, new in Jakarta Persistence 4)
 * are passed to Hibernate ORM, so that the listener applies to entities without being referenced from them.
 */
public class DiscoverableEntityListenerTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(Book.class, TitleAuditor.class));

    @Inject
    EntityManager em;

    @Test
    @Transactional
    public void entityListener() {
        Book book = new Book();
        book.title = "entityListener";
        em.persist(book);

        assertThat(book.title).isEqualTo("entityListener (audited)");
    }

    @EntityListener
    public static class TitleAuditor {
        @PrePersist
        public void prePersist(Book book) {
            book.title = book.title + " (audited)";
        }
    }

    // Deliberately NOT referencing the listener through @EntityListeners
    @Entity(name = "Book")
    public static class Book {
        @Id
        @GeneratedValue
        public Long id;

        public String title;
    }
}
