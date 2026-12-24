package io.quarkus.hibernate.orm.deployment;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import io.quarkus.hibernate.orm.runtime.boot.xml.RecordableXmlMapping;

public record JpaPersistenceUnitModel(Set<String> entityClassNames,
        Set<String> allModelClassNames,
        Set<String> modelPackageNames, Set<String> modelModuleNames,
        List<RecordableXmlMapping> xmlMappings) {
    public JpaPersistenceUnitModel(Set<String> entityClassNames, Set<String> allModelClassNames,
            Set<String> modelPackageNames, List<RecordableXmlMapping> xmlMappings) {
        this(entityClassNames, allModelClassNames, modelPackageNames, new TreeSet<>(), xmlMappings);
    }

    public JpaPersistenceUnitModel() {
        this(new TreeSet<>(), new TreeSet<>(), new TreeSet<>(), new ArrayList<>());
    }

    public List<String> allModelClassNamesInBindingOrder() {
        return inBindingOrder(allModelClassNames, entityClassNames);
    }

    /**
     * @return All model class names, in the order they should be passed to Hibernate ORM:
     *         non-entity types first, then entity types.
     *         Within each group, the input order is preserved (including explicitly listed XML classes).
     *         <p>
     *         Jakarta Persistence defines which annotations are discoverable and leaves the binding order to the provider.
     *         The order matters because Hibernate ORM binds annotated classes one by one, in the order they are passed to it
     *         (see {@code AnnotationMetadataSourceProcessorImpl#processEntityHierarchies}; it only reorders classes
     *         so that superclasses are bound before their subclasses).
     *         Some registrations are only applied when the class declaring them gets bound
     *         (see {@code AnnotationBinder#bindClass}), but are looked up as soon as an entity property needing them
     *         gets bound. This is the case at least for:
     *         <ul>
     *         <li>{@code @TypeRegistration}, applied through {@code InFlightMetadataCollector#registerUserType}
     *         and looked up in {@code BasicValueBinder} through {@code findRegisteredUserType};</li>
     *         <li>{@code @EmbeddableInstantiatorRegistration}, applied through
     *         {@code InFlightMetadataCollector#registerEmbeddableInstantiator}
     *         and looked up in {@code EmbeddableBinder}/{@code CollectionBinder}
     *         through {@code findRegisteredEmbeddableInstantiator}.</li>
     *         </ul>
     *         As a result, such a registration only affects entities bound <em>after</em> the class declaring it.
     *         When the registration is declared on a non-entity class (e.g. a class that only holds discoverable
     *         annotations), the alphabetical order would make the outcome depend on class names:
     *         an entity {@code Parcel} would be bound before a holder {@code TypeRegistrationHolder},
     *         and would fail to boot because the user type for one of its properties is unknown.
     *         Passing non-entity types first ensures registrations declared on them affect all entities.
     *         <p>
     *         This does not change anything for registrations declared on entities:
     *         those still only affect entities bound after the declaring entity, as before.
     *         The workaround could be removed if Hibernate ORM applied these registrations before binding any entity,
     *         as it already does for {@code @CompositeTypeRegistration}
     *         (see {@code AnnotationMetadataSourceProcessorImpl#processTypeDefinitions}).
     */
    public static List<String> inBindingOrder(Collection<String> allModelClassNames, Set<String> entityClassNames) {
        List<String> result = new ArrayList<>(allModelClassNames.size());
        List<String> entities = new ArrayList<>();
        for (String className : allModelClassNames) {
            if (entityClassNames.contains(className)) {
                entities.add(className);
            } else {
                result.add(className);
            }
        }
        result.addAll(entities);
        return result;
    }
}
