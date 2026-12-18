package io.quarkus.it.jpa.discoverable;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.hibernate.SessionFactory;

/**
 * Exposes the effect of metadata declared on non-entity classes through discoverable annotations,
 * see {@link DiscoverableHolders}.
 */
@Path("/discoverable")
@ApplicationScoped
@Produces(MediaType.TEXT_PLAIN)
public class DiscoverableResource {

    @Inject
    EntityManager em;

    @Inject
    SessionFactory sessionFactory;

    @GET
    @Path("/named-query")
    @Transactional
    public String namedQuery() {
        persistItem("named-query");
        return String.join(",", em.createNamedQuery(DiscoverableHolders.NAMED_QUERY, DiscoverableItem.class)
                .setParameter("title", "named-query")
                .getResultList().stream().map(item -> item.title).toList());
    }

    @GET
    @Path("/package-query")
    @Transactional
    public long queryDeclaredInSubpackage() {
        persistItem("package-query");
        return em.createNamedQuery("DiscoverableItem.countByTitle", Long.class)
                .setParameter("title", "package-query").getSingleResult();
    }

    @GET
    @Path("/sequence-generator")
    @Transactional
    public String sequenceGenerator() {
        return String.valueOf(persistItem("sequence-generator").id);
    }

    @GET
    @Path("/converter-registration")
    @Transactional
    public String converterRegistration() {
        return nativeColumnValue("sku", persistItem("converter-registration").id);
    }

    @GET
    @Path("/java-type-registration")
    @Transactional
    public String javaTypeRegistration() {
        return nativeColumnValue("isbn", persistItem("java-type-registration").id);
    }

    @GET
    @Path("/type-registration")
    @Transactional
    public String typeRegistration() {
        return nativeColumnValue("barcode", persistItem("type-registration").id);
    }

    @GET
    @Path("/composite-type-registration")
    @Transactional
    public String compositeTypeRegistration() {
        DiscoverableTypes.Range range = em.find(DiscoverableItem.class, persistItem("composite-type-registration").id).range;
        return range.from() + "-" + range.to();
    }

    @GET
    @Path("/embeddable-instantiator-registration")
    @Transactional
    public String embeddableInstantiatorRegistration() {
        DiscoverableTypes.Dimensions dimensions = em.find(DiscoverableItem.class,
                persistItem("embeddable-instantiator-registration").id).dimensions;
        return dimensions.height + "x" + dimensions.width + ";createdByCustomInstantiator="
                + dimensions.createdByCustomInstantiator;
    }

    @GET
    @Path("/custom-annotation")
    public String customAnnotation() {
        return String.valueOf(sessionFactory.getDefinedFilterNames()
                .contains(DiscoverableHolders.CUSTOM_ANNOTATION_FILTER));
    }

    private DiscoverableItem persistItem(String title) {
        DiscoverableItem item = new DiscoverableItem();
        item.title = title;
        item.sku = new DiscoverableTypes.Sku("1");
        item.isbn = new DiscoverableTypes.Isbn("2");
        item.barcode = new DiscoverableTypes.Barcode("3");
        item.range = new DiscoverableTypes.Range(4, 5);
        item.dimensions = new DiscoverableTypes.Dimensions(6, 7, false);
        em.persist(item);
        em.flush();
        em.clear();
        return item;
    }

    private String nativeColumnValue(String column, Long id) {
        return (String) em.createNativeQuery("select " + column + " from DiscoverableItem where id = :id")
                .setParameter("id", id)
                .getSingleResult();
    }
}
