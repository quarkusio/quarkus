package io.quarkus.hibernate.orm.discoverable;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.Index;
import org.jboss.jandex.Indexer;
import org.junit.jupiter.api.Test;

/**
 * Ensures every discoverable annotation in the Jakarta Persistence and Hibernate ORM JARs is used
 * at type or package level in at least one test of this package
 * (each of those tests checks that Hibernate ORM actually takes the annotated element into account),
 * so that a Jakarta Persistence/Hibernate ORM upgrade introducing a new discoverable annotation
 * makes this test fail until a test is added for it.
 * <p>
 * Note {@code jakarta.data.repository.Repository} is treated as discoverable by the specification
 * even though it is not meta-annotated with {@code @Discoverable}, so it is not checked here.
 * Its discovery happens outside of {@code JpaJandexScavenger} and is tested in
 * {@code io.quarkus.hibernate.orm.deployment.jakartadata.JakartaDataProcessorTest#registersAnnotatedAndUnannotatedRepositoryInterfacesOnceInTheirPersistenceUnits}.
 */
public class DiscoverableAnnotationsCoverageTest {

    /**
     * Discoverable annotations that don't get a dedicated test in this package,
     * because their discovery is either already tested elsewhere, or has no observable effect.
     * <p>
     * Their discovery by {@code JpaJandexScavenger} is still tested explicitly
     * in {@code io.quarkus.hibernate.orm.deployment.JpaJandexScavengerDiscoverableTest}.
     */
    private static final Set<DotName> COVERED_BY_OTHER_TESTS = Set.of(
            // Already a discovery test in practice: in AttributeConverterAutoApplyTest, the entity never references
            // the converter, so the conversion only happens if the converter class is discovered.
            // See io.quarkus.hibernate.orm.attributeconverter.AttributeConverterAutoApplyTest
            DotName.createSimple("jakarta.persistence.Converter"),
            // A mapped superclass only has an effect when an entity extends it, and then it is collected
            // as part of the entity's class hierarchy anyway; a standalone mapped superclass has no observable effect.
            // Entity hierarchies involving mapped superclasses are used in many tests,
            // see e.g. io.quarkus.hibernate.orm.applicationfieldaccess.PublicFieldAccessInheritanceTest
            DotName.createSimple("jakarta.persistence.MappedSuperclass"),
            // Only meaningful on entities, which are always discovered; Hibernate ORM finds the listener classes
            // through this annotation, not through discovery. On a non-entity class, it has no defined meaning.
            // See e.g. io.quarkus.hibernate.orm.JpaListenerOnPrivateMethodOfApplicationScopedCdiBeanTest
            DotName.createSimple("jakarta.persistence.EntityListeners"));

    @Test
    public void everyDiscoverableAnnotationInLibrariesIsTested() throws Exception {
        Set<DotName> discoverable = DiscoverableTestUtils.discoverableAnnotationsInLibraries();

        Set<DotName> covered = new TreeSet<>(COVERED_BY_OTHER_TESTS);
        for (ClassInfo classInfo : indexThisPackage().getKnownClasses()) {
            for (AnnotationInstance annotation : classInfo.declaredAnnotations()) {
                covered.add(annotation.name());
            }
        }

        assertThat(covered)
                .as("Annotation types bearing @Discoverable in libraries must all be tested in package "
                        + getClass().getPackageName())
                .containsAll(discoverable);
    }

    @Test
    public void coveredByOtherTestsIsUpToDate() throws Exception {
        assertThat(DiscoverableTestUtils.discoverableAnnotationsInLibraries()).containsAll(COVERED_BY_OTHER_TESTS);
    }

    private Index indexThisPackage() throws IOException, URISyntaxException {
        Path packageDirectory = Path.of(getClass().getResource("").toURI());
        Indexer indexer = new Indexer();
        List<Path> classFiles;
        try (Stream<Path> paths = Files.walk(packageDirectory)) {
            classFiles = paths.filter(path -> path.toString().endsWith(".class")).toList();
        }
        for (Path classFile : classFiles) {
            try (InputStream stream = Files.newInputStream(classFile)) {
                indexer.index(stream);
            }
        }
        return indexer.complete();
    }
}
