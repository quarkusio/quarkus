package io.quarkus.hibernate.orm.discoverable;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;

import org.hibernate.SessionFactory;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.metamodel.CollectionClassification;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.hibernate.orm.discoverable.listsemantics.Playlist;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Tests that a package bearing {@code @DefaultListSemantics} (a discoverable annotation that can only be applied
 * to packages) is passed to Hibernate ORM, so that the default list semantics apply.
 */
public class DiscoverableDefaultListSemanticsTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            // Includes package-info
            .withApplicationRoot(jar -> jar.addPackage(Playlist.class.getPackage()))
            .overrideConfigKey("quarkus.hibernate-orm.packages", DiscoverableDefaultListSemanticsTest.class.getPackageName());

    @Inject
    SessionFactory sessionFactory;

    @Test
    public void defaultListSemantics() {
        CollectionClassification classification = sessionFactory.unwrap(SessionFactoryImplementor.class)
                .getMappingMetamodel()
                .getCollectionDescriptor(Playlist.class.getName() + ".tracks")
                .getCollectionSemantics()
                .getCollectionClassification();

        // Without @DefaultListSemantics(LIST), the classification would be BAG
        assertThat(classification).isEqualTo(CollectionClassification.LIST);
    }
}
