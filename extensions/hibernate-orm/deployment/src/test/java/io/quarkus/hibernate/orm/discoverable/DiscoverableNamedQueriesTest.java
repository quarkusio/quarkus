package io.quarkus.hibernate.orm.discoverable;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;
import jakarta.persistence.ColumnResult;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.NamedNativeQuery;
import jakarta.persistence.NamedNativeStatement;
import jakarta.persistence.NamedQuery;
import jakarta.persistence.NamedStatement;
import jakarta.persistence.NamedStoredProcedureQuery;
import jakarta.persistence.SqlResultSetMapping;
import jakarta.transaction.Transactional;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * Tests that non-entity classes bearing a discoverable query-related annotation
 * (Jakarta Persistence 4 {@code @Discoverable}) are passed to Hibernate ORM,
 * so that the queries/mappings/graphs they declare are available at runtime.
 * <p>
 * Each holder class bears exactly one discoverable annotation
 * (or several instances of one repeatable annotation, which javac stores in the container annotation,
 * e.g. {@code @NamedQueries}), so that each test covers exactly one annotation type.
 */
public class DiscoverableNamedQueriesTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(Book.class,
                            JpaNamedQueryHolder.class, JpaNamedQueriesHolder.class,
                            JpaNamedNativeQueryHolder.class, JpaNamedNativeQueriesHolder.class,
                            JpaNamedStatementHolder.class, JpaNamedStatementsHolder.class,
                            JpaNamedNativeStatementHolder.class, JpaNamedNativeStatementsHolder.class,
                            JpaSqlResultSetMappingHolder.class, JpaSqlResultSetMappingsHolder.class,
                            JpaNamedStoredProcedureQueryHolder.class, JpaNamedStoredProcedureQueriesHolder.class,
                            HibernateNamedQueryHolder.class, HibernateNamedQueriesHolder.class,
                            HibernateNamedNativeQueryHolder.class, HibernateNamedNativeQueriesHolder.class,
                            HibernateNamedEntityGraphHolder.class, HibernateNamedEntityGraphsHolder.class));

    @Inject
    EntityManager em;

    // ---------------------------------------------------------------------------------------------------------------
    // Jakarta Persistence annotations

    @Test
    @Transactional
    public void jpaNamedQuery() {
        persistBook("jpaNamedQuery");
        assertThat(em.createNamedQuery("JpaNamedQueryHolder.byTitle", Book.class)
                .setParameter("title", "jpaNamedQuery")
                .getResultList())
                .extracting(b -> b.title).containsExactly("jpaNamedQuery");
    }

    @Test
    @Transactional
    public void jpaNamedQueries() {
        persistBook("jpaNamedQueries");
        assertThat(em.createNamedQuery("JpaNamedQueriesHolder.byTitle1", Book.class)
                .setParameter("title", "jpaNamedQueries")
                .getResultList())
                .extracting(b -> b.title).containsExactly("jpaNamedQueries");
        assertThat(em.createNamedQuery("JpaNamedQueriesHolder.byTitle2", Book.class)
                .setParameter("title", "jpaNamedQueries")
                .getResultList())
                .extracting(b -> b.title).containsExactly("jpaNamedQueries");
    }

    @Test
    @Transactional
    public void jpaNamedNativeQuery() {
        persistBook("jpaNamedNativeQuery");
        assertThat(em.createNamedQuery("JpaNamedNativeQueryHolder.titles")
                .setParameter("title", "jpaNamedNativeQuery")
                .getResultList())
                .containsExactly("jpaNamedNativeQuery");
    }

    @Test
    @Transactional
    public void jpaNamedNativeQueries() {
        persistBook("jpaNamedNativeQueries");
        assertThat(em.createNamedQuery("JpaNamedNativeQueriesHolder.titles1")
                .setParameter("title", "jpaNamedNativeQueries")
                .getResultList())
                .containsExactly("jpaNamedNativeQueries");
        assertThat(em.createNamedQuery("JpaNamedNativeQueriesHolder.titles2")
                .setParameter("title", "jpaNamedNativeQueries")
                .getResultList())
                .containsExactly("jpaNamedNativeQueries");
    }

    @Test
    @Transactional
    public void jpaNamedStatement() {
        persistBook("jpaNamedStatement");
        assertThat(em.createNamedStatement("JpaNamedStatementHolder.retitle")
                .setParameter("oldTitle", "jpaNamedStatement")
                .setParameter("newTitle", "jpaNamedStatement-renamed")
                .execute())
                .isEqualTo(1);
    }

    @Test
    @Transactional
    public void jpaNamedStatements() {
        persistBook("jpaNamedStatements");
        assertThat(em.createNamedStatement("JpaNamedStatementsHolder.retitle1")
                .setParameter("oldTitle", "jpaNamedStatements")
                .setParameter("newTitle", "jpaNamedStatements-renamed")
                .execute())
                .isEqualTo(1);
        assertThat(em.createNamedStatement("JpaNamedStatementsHolder.retitle2")
                .setParameter("oldTitle", "jpaNamedStatements-renamed")
                .setParameter("newTitle", "jpaNamedStatements-renamed-again")
                .execute())
                .isEqualTo(1);
    }

    @Test
    @Transactional
    public void jpaNamedNativeStatement() {
        persistBook("jpaNamedNativeStatement");
        assertThat(em.createNamedStatement("JpaNamedNativeStatementHolder.retitle").execute())
                .isEqualTo(1);
    }

    @Test
    @Transactional
    public void jpaNamedNativeStatements() {
        persistBook("jpaNamedNativeStatements");
        assertThat(em.createNamedStatement("JpaNamedNativeStatementsHolder.retitle1").execute())
                .isEqualTo(1);
        assertThat(em.createNamedStatement("JpaNamedNativeStatementsHolder.retitle2").execute())
                .isEqualTo(1);
    }

    @Test
    @Transactional
    public void jpaSqlResultSetMapping() {
        persistBook("jpaSqlResultSetMapping");
        assertThat(em.createNativeQuery("select b.title as title from Book b where b.title = :title",
                "JpaSqlResultSetMappingHolder.title")
                .setParameter("title", "jpaSqlResultSetMapping")
                .getResultList())
                .containsExactly("jpaSqlResultSetMapping");
    }

    @Test
    @Transactional
    public void jpaSqlResultSetMappings() {
        persistBook("jpaSqlResultSetMappings");
        assertThat(em.createNativeQuery("select b.title as title from Book b where b.title = :title",
                "JpaSqlResultSetMappingsHolder.title1")
                .setParameter("title", "jpaSqlResultSetMappings")
                .getResultList())
                .containsExactly("jpaSqlResultSetMappings");
        assertThat(em.createNativeQuery("select b.title as title from Book b where b.title = :title",
                "JpaSqlResultSetMappingsHolder.title2")
                .setParameter("title", "jpaSqlResultSetMappings")
                .getResultList())
                .containsExactly("jpaSqlResultSetMappings");
    }

    @Test
    @Transactional
    public void jpaNamedStoredProcedureQuery() {
        // We don't execute the procedure (it doesn't exist); creating the query fails if it is not registered.
        assertThat(em.createNamedStoredProcedureQuery("JpaNamedStoredProcedureQueryHolder.proc")).isNotNull();
    }

    @Test
    @Transactional
    public void jpaNamedStoredProcedureQueries() {
        // We don't execute the procedures (they don't exist); creating the queries fails if they are not registered.
        assertThat(em.createNamedStoredProcedureQuery("JpaNamedStoredProcedureQueriesHolder.proc1")).isNotNull();
        assertThat(em.createNamedStoredProcedureQuery("JpaNamedStoredProcedureQueriesHolder.proc2")).isNotNull();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Hibernate ORM annotations

    @Test
    @Transactional
    public void hibernateNamedQuery() {
        persistBook("hibernateNamedQuery");
        assertThat(em.createNamedQuery("HibernateNamedQueryHolder.byTitle", Book.class)
                .setParameter("title", "hibernateNamedQuery")
                .getResultList())
                .extracting(b -> b.title).containsExactly("hibernateNamedQuery");
    }

    @Test
    @Transactional
    public void hibernateNamedQueries() {
        persistBook("hibernateNamedQueries");
        assertThat(em.createNamedQuery("HibernateNamedQueriesHolder.byTitle1", Book.class)
                .setParameter("title", "hibernateNamedQueries")
                .getResultList())
                .extracting(b -> b.title).containsExactly("hibernateNamedQueries");
        assertThat(em.createNamedQuery("HibernateNamedQueriesHolder.byTitle2", Book.class)
                .setParameter("title", "hibernateNamedQueries")
                .getResultList())
                .extracting(b -> b.title).containsExactly("hibernateNamedQueries");
    }

    @Test
    @Transactional
    public void hibernateNamedNativeQuery() {
        persistBook("hibernateNamedNativeQuery");
        assertThat(em.createNamedQuery("HibernateNamedNativeQueryHolder.titles")
                .setParameter("title", "hibernateNamedNativeQuery")
                .getResultList())
                .containsExactly("hibernateNamedNativeQuery");
    }

    @Test
    @Transactional
    public void hibernateNamedNativeQueries() {
        persistBook("hibernateNamedNativeQueries");
        assertThat(em.createNamedQuery("HibernateNamedNativeQueriesHolder.titles1")
                .setParameter("title", "hibernateNamedNativeQueries")
                .getResultList())
                .containsExactly("hibernateNamedNativeQueries");
        assertThat(em.createNamedQuery("HibernateNamedNativeQueriesHolder.titles2")
                .setParameter("title", "hibernateNamedNativeQueries")
                .getResultList())
                .containsExactly("hibernateNamedNativeQueries");
    }

    // Hibernate ORM only binds @org.hibernate.annotations.NamedEntityGraph on entities, packages and modules,
    // so a non-entity holder is ignored even though Quarkus does pass it to Hibernate ORM
    // (which JpaJandexScavengerDiscoverableTest checks):
    // - For non-entity classes, AnnotationBinder#bindClass binds named queries, type registrations, etc.,
    //   but not named entity graphs.
    // - Named entity graphs are only bound by AnnotationBinder#bindDescriptor (packages and modules)
    //   and by EntityBinder (entities).
    // - This matches the Javadoc of @org.hibernate.annotations.NamedEntityGraph, which only mentions
    //   root entity classes and packages/modules as targets,
    //   even though its @Target includes TYPE and it is meta-annotated with @Discoverable.
    // These tests should be enabled if Hibernate ORM starts binding this annotation on any class.
    @Disabled("Hibernate ORM ignores @org.hibernate.annotations.NamedEntityGraph on non-entity classes")
    @Test
    @Transactional
    public void hibernateNamedEntityGraph() {
        // getEntityGraph throws IllegalArgumentException if the graph is not registered
        assertThat(em.getEntityGraph("HibernateNamedEntityGraphHolder.graph")).isNotNull();
    }

    // See hibernateNamedEntityGraph() for why this test is disabled.
    @Disabled("Hibernate ORM ignores @org.hibernate.annotations.NamedEntityGraph on non-entity classes")
    @Test
    @Transactional
    public void hibernateNamedEntityGraphs() {
        // getEntityGraph throws IllegalArgumentException if the graph is not registered
        assertThat(em.getEntityGraph("HibernateNamedEntityGraphsHolder.graph1")).isNotNull();
        assertThat(em.getEntityGraph("HibernateNamedEntityGraphsHolder.graph2")).isNotNull();
    }

    private void persistBook(String title) {
        Book book = new Book();
        book.title = title;
        em.persist(book);
        // Make sure native queries and bulk statements see the book
        em.flush();
    }

    @Entity(name = "Book")
    public static class Book {
        @Id
        @GeneratedValue
        public Long id;

        public String title;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Holders for Jakarta Persistence annotations

    @NamedQuery(name = "JpaNamedQueryHolder.byTitle", query = "select b from Book b where b.title = :title")
    public static class JpaNamedQueryHolder {
    }

    // javac stores repeated annotations in the container annotation: @NamedQueries
    @NamedQuery(name = "JpaNamedQueriesHolder.byTitle1", query = "select b from Book b where b.title = :title")
    @NamedQuery(name = "JpaNamedQueriesHolder.byTitle2", query = "select b from Book b where b.title = :title")
    public static class JpaNamedQueriesHolder {
    }

    @NamedNativeQuery(name = "JpaNamedNativeQueryHolder.titles", query = "select b.title from Book b where b.title = :title")
    public static class JpaNamedNativeQueryHolder {
    }

    @NamedNativeQuery(name = "JpaNamedNativeQueriesHolder.titles1", query = "select b.title from Book b where b.title = :title")
    @NamedNativeQuery(name = "JpaNamedNativeQueriesHolder.titles2", query = "select b.title from Book b where b.title = :title")
    public static class JpaNamedNativeQueriesHolder {
    }

    @NamedStatement(name = "JpaNamedStatementHolder.retitle", statement = "update Book set title = :newTitle where title = :oldTitle")
    public static class JpaNamedStatementHolder {
    }

    @NamedStatement(name = "JpaNamedStatementsHolder.retitle1", statement = "update Book set title = :newTitle where title = :oldTitle")
    @NamedStatement(name = "JpaNamedStatementsHolder.retitle2", statement = "update Book set title = :newTitle where title = :oldTitle")
    public static class JpaNamedStatementsHolder {
    }

    @NamedNativeStatement(name = "JpaNamedNativeStatementHolder.retitle", statement = "update Book set title = 'jpaNamedNativeStatement-renamed' where title = 'jpaNamedNativeStatement'")
    public static class JpaNamedNativeStatementHolder {
    }

    @NamedNativeStatement(name = "JpaNamedNativeStatementsHolder.retitle1", statement = "update Book set title = 'jpaNamedNativeStatements-renamed' where title = 'jpaNamedNativeStatements'")
    @NamedNativeStatement(name = "JpaNamedNativeStatementsHolder.retitle2", statement = "update Book set title = 'jpaNamedNativeStatements-renamed-again' where title = 'jpaNamedNativeStatements-renamed'")
    public static class JpaNamedNativeStatementsHolder {
    }

    @SqlResultSetMapping(name = "JpaSqlResultSetMappingHolder.title", columns = @ColumnResult(name = "title"))
    public static class JpaSqlResultSetMappingHolder {
    }

    @SqlResultSetMapping(name = "JpaSqlResultSetMappingsHolder.title1", columns = @ColumnResult(name = "title"))
    @SqlResultSetMapping(name = "JpaSqlResultSetMappingsHolder.title2", columns = @ColumnResult(name = "title"))
    public static class JpaSqlResultSetMappingsHolder {
    }

    @NamedStoredProcedureQuery(name = "JpaNamedStoredProcedureQueryHolder.proc", procedureName = "some_procedure")
    public static class JpaNamedStoredProcedureQueryHolder {
    }

    @NamedStoredProcedureQuery(name = "JpaNamedStoredProcedureQueriesHolder.proc1", procedureName = "some_procedure")
    @NamedStoredProcedureQuery(name = "JpaNamedStoredProcedureQueriesHolder.proc2", procedureName = "some_procedure")
    public static class JpaNamedStoredProcedureQueriesHolder {
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Holders for Hibernate ORM annotations

    @org.hibernate.annotations.NamedQuery(name = "HibernateNamedQueryHolder.byTitle", query = "from Book where title = :title")
    public static class HibernateNamedQueryHolder {
    }

    @org.hibernate.annotations.NamedQuery(name = "HibernateNamedQueriesHolder.byTitle1", query = "from Book where title = :title")
    @org.hibernate.annotations.NamedQuery(name = "HibernateNamedQueriesHolder.byTitle2", query = "from Book where title = :title")
    public static class HibernateNamedQueriesHolder {
    }

    @org.hibernate.annotations.NamedNativeQuery(name = "HibernateNamedNativeQueryHolder.titles", query = "select b.title from Book b where b.title = :title")
    public static class HibernateNamedNativeQueryHolder {
    }

    @org.hibernate.annotations.NamedNativeQuery(name = "HibernateNamedNativeQueriesHolder.titles1", query = "select b.title from Book b where b.title = :title")
    @org.hibernate.annotations.NamedNativeQuery(name = "HibernateNamedNativeQueriesHolder.titles2", query = "select b.title from Book b where b.title = :title")
    public static class HibernateNamedNativeQueriesHolder {
    }

    @org.hibernate.annotations.NamedEntityGraph(root = Book.class, name = "HibernateNamedEntityGraphHolder.graph", graph = "title")
    public static class HibernateNamedEntityGraphHolder {
    }

    @org.hibernate.annotations.NamedEntityGraph(root = Book.class, name = "HibernateNamedEntityGraphsHolder.graph1", graph = "title")
    @org.hibernate.annotations.NamedEntityGraph(root = Book.class, name = "HibernateNamedEntityGraphsHolder.graph2", graph = "title")
    public static class HibernateNamedEntityGraphsHolder {
    }
}
