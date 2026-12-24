package io.quarkus.hibernate.orm.discoverable;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.TableGenerator;
import jakarta.transaction.Transactional;

import org.hibernate.cfg.JpaComplianceSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * Tests that non-entity classes bearing a discoverable generator annotation
 * (Jakarta Persistence 4 {@code @Discoverable}) are passed to Hibernate ORM,
 * so that the generators they declare are used by entities referencing them by name.
 * <p>
 * Each generator uses a distinctive initial value, so that we can tell it apart from
 * a default generator that Hibernate ORM may create when it doesn't know the generator name.
 * <p>
 * This test enables {@value JpaComplianceSettings#JPA_ID_GENERATOR_GLOBAL_SCOPE_COMPLIANCE},
 * because discovery alone is not enough for the generators to be usable:
 * <ul>
 * <li>Jakarta Persistence mandates that generator names are global to the persistence unit,
 * but by default Hibernate ORM 8 does not: the setting defaults to the value of {@code hibernate.jpa.compliance},
 * itself {@code false} by default.</li>
 * <li>When the setting is disabled, Hibernate ORM only registers class-level generators globally
 * if they are declared on a {@code package-info} (see {@code GlobalRegistrationsImpl#collectIdGenerators(ClassDetails)}).
 * A generator declared on a class is then only visible to the entity declaring it,
 * so a generator declared on a non-entity class cannot be referenced by any entity.</li>
 * <li>When an entity references an unknown generator name, Hibernate ORM silently falls back to a default generator,
 * so without the setting, these tests would fail on the initial value assertions, not on startup.</li>
 * </ul>
 * Quarkus does pass the holder classes to Hibernate ORM either way (see {@code JpaJandexScavengerDiscoverableTest}).
 * Hibernate ORM documents that the setting will be removed in 9.0, when generator names will always be global;
 * this override can be removed then.
 */
public class DiscoverableGeneratorsTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar
                    .addClasses(SequenceGeneratorHolder.class, RepeatedSequenceGeneratorHolder.class,
                            TableGeneratorHolder.class, RepeatedTableGeneratorHolder.class,
                            SequenceEntity.class, RepeatedSequenceEntity1.class, RepeatedSequenceEntity2.class,
                            TableEntity.class, RepeatedTableEntity1.class, RepeatedTableEntity2.class))
            .overrideConfigKey("quarkus.hibernate-orm.unsupported-properties.\""
                    + JpaComplianceSettings.JPA_ID_GENERATOR_GLOBAL_SCOPE_COMPLIANCE + "\"", "true");

    @Inject
    EntityManager em;

    @Test
    @Transactional
    public void sequenceGenerator() {
        SequenceEntity entity = new SequenceEntity();
        em.persist(entity);
        assertThat(entity.id).isBetween(1000L, 1010L);
    }

    @Test
    @Transactional
    public void repeatedSequenceGenerator() {
        RepeatedSequenceEntity1 entity1 = new RepeatedSequenceEntity1();
        em.persist(entity1);
        assertThat(entity1.id).isBetween(2000L, 2010L);
        RepeatedSequenceEntity2 entity2 = new RepeatedSequenceEntity2();
        em.persist(entity2);
        assertThat(entity2.id).isBetween(3000L, 3010L);
    }

    @Test
    @Transactional
    public void tableGenerator() {
        TableEntity entity = new TableEntity();
        em.persist(entity);
        assertThat(entity.id).isBetween(1000L, 1010L);
    }

    @Test
    @Transactional
    public void repeatedTableGenerator() {
        RepeatedTableEntity1 entity1 = new RepeatedTableEntity1();
        em.persist(entity1);
        assertThat(entity1.id).isBetween(2000L, 2010L);
        RepeatedTableEntity2 entity2 = new RepeatedTableEntity2();
        em.persist(entity2);
        assertThat(entity2.id).isBetween(3000L, 3010L);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Holders

    @SequenceGenerator(name = "DiscoverableSequence", sequenceName = "discoverable_seq", initialValue = 1000, allocationSize = 1)
    public static class SequenceGeneratorHolder {
    }

    // javac stores repeated annotations in the container annotation @SequenceGenerators,
    // which is NOT itself discoverable: the holder must still be discovered.
    @SequenceGenerator(name = "DiscoverableRepeatedSequence1", sequenceName = "discoverable_repeated_seq1", initialValue = 2000, allocationSize = 1)
    @SequenceGenerator(name = "DiscoverableRepeatedSequence2", sequenceName = "discoverable_repeated_seq2", initialValue = 3000, allocationSize = 1)
    public static class RepeatedSequenceGeneratorHolder {
    }

    @TableGenerator(name = "DiscoverableTable", table = "discoverable_ids", initialValue = 1000, allocationSize = 1)
    public static class TableGeneratorHolder {
    }

    // javac stores repeated annotations in the container annotation @TableGenerators,
    // which is NOT itself discoverable: the holder must still be discovered.
    @TableGenerator(name = "DiscoverableRepeatedTable1", table = "discoverable_repeated_ids1", initialValue = 2000, allocationSize = 1)
    @TableGenerator(name = "DiscoverableRepeatedTable2", table = "discoverable_repeated_ids2", initialValue = 3000, allocationSize = 1)
    public static class RepeatedTableGeneratorHolder {
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Entities using the generators

    @Entity
    public static class SequenceEntity {
        @Id
        @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "DiscoverableSequence")
        public Long id;
    }

    @Entity
    public static class RepeatedSequenceEntity1 {
        @Id
        @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "DiscoverableRepeatedSequence1")
        public Long id;
    }

    @Entity
    public static class RepeatedSequenceEntity2 {
        @Id
        @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "DiscoverableRepeatedSequence2")
        public Long id;
    }

    @Entity
    public static class TableEntity {
        @Id
        @GeneratedValue(strategy = GenerationType.TABLE, generator = "DiscoverableTable")
        public Long id;
    }

    @Entity
    public static class RepeatedTableEntity1 {
        @Id
        @GeneratedValue(strategy = GenerationType.TABLE, generator = "DiscoverableRepeatedTable1")
        public Long id;
    }

    @Entity
    public static class RepeatedTableEntity2 {
        @Id
        @GeneratedValue(strategy = GenerationType.TABLE, generator = "DiscoverableRepeatedTable2")
        public Long id;
    }
}
