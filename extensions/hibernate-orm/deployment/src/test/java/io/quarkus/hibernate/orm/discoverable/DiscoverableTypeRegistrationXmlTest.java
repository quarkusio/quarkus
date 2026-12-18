package io.quarkus.hibernate.orm.discoverable;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.hibernate.orm.discoverable.DiscoverableTypeRegistrationTest.Barcode;
import io.quarkus.hibernate.orm.discoverable.DiscoverableTypeRegistrationTest.Parcel;
import io.quarkus.test.QuarkusExtensionTest;

public class DiscoverableTypeRegistrationXmlTest {

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest().withApplicationRoot(jar -> jar
            .addClass(DiscoverableTypeRegistrationTest.class)
            .addClasses(DiscoverableTypeRegistrationTest.class.getDeclaredClasses())
            .addAsManifestResource("META-INF/discoverable-type-registration.xml", "persistence.xml"));

    @Inject
    EntityManager em;

    @Test
    @Transactional
    void discoveredRegistrationAppliesToExplicitlyListedEntity() {
        Parcel parcel = new Parcel();
        parcel.barcode = new Barcode("111");
        em.persist(parcel);
        em.flush();
        assertThat(em.createNativeQuery("select barcode from Parcel where id = :id", String.class)
                .setParameter("id", parcel.id).getSingleResult()).isEqualTo("barcode:111");
    }
}
