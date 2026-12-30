package io.quarkus.hibernate.orm.discoverable;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.lang.constant.ClassDesc;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.Set;
import java.util.TreeSet;

import jakarta.persistence.EntityManager;
import jakarta.persistence.NamedQueries;

import org.hibernate.Hibernate;
import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.DotName;
import org.jboss.jandex.Index;
import org.jboss.jandex.Indexer;

import io.quarkus.deployment.index.IndexingUtil;
import io.smallrye.classfile.Annotation;
import io.smallrye.classfile.AnnotationElement;
import io.smallrye.classfile.AnnotationValue;
import io.smallrye.classfile.ClassFile;
import io.smallrye.classfile.attribute.ModuleAttribute;
import io.smallrye.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import io.smallrye.classfile.extras.constant.ModuleDesc;

/**
 * Utilities for tests about {@code jakarta.persistence.spi.Discoverable}.
 */
public final class DiscoverableTestUtils {

    public static final DotName DISCOVERABLE = DotName.createSimple("jakarta.persistence.spi.Discoverable");

    private DiscoverableTestUtils() {
    }

    /**
     * @return The names of all annotation types meta-annotated with {@code @Discoverable}
     *         in the Jakarta Persistence and Hibernate ORM JARs on the test classpath.
     */
    public static Set<DotName> discoverableAnnotationsInLibraries() throws IOException {
        Set<DotName> result = new TreeSet<>();
        result.addAll(discoverableAnnotationsIn(IndexingUtil.indexJar(jarOf(EntityManager.class))));
        result.addAll(discoverableAnnotationsIn(IndexingUtil.indexJar(jarOf(Hibernate.class))));
        return result;
    }

    private static Set<DotName> discoverableAnnotationsIn(Index index) {
        Set<DotName> result = new TreeSet<>();
        for (AnnotationInstance instance : index.getAnnotations(DISCOVERABLE)) {
            AnnotationTarget target = instance.target();
            if (target.kind() == AnnotationTarget.Kind.CLASS && target.asClass().isAnnotation()) {
                result.add(target.asClass().name());
            }
        }
        return result;
    }

    public static Index indexModule(String moduleName, Class<?>... types) throws IOException {
        var indexer = new Indexer();
        var annotation = Annotation.of(ClassDesc.of(NamedQueries.class.getName()),
                AnnotationElement.of("value", AnnotationValue.ofArray()));
        byte[] descriptor = ClassFile.of().buildModule(ModuleAttribute.of(ModuleDesc.of(moduleName),
                module -> module.requires(ModuleDesc.of("java.base"), ClassFile.ACC_MANDATED, null)),
                builder -> builder.with(RuntimeVisibleAnnotationsAttribute.of(annotation)));
        indexer.index(new ByteArrayInputStream(descriptor));
        for (Class<?> type : types) {
            indexer.indexClass(type);
        }
        return indexer.complete();
    }

    private static File jarOf(Class<?> clazz) {
        URL url = clazz.getProtectionDomain().getCodeSource().getLocation();
        if (!url.getProtocol().equals("file")) {
            throw new IllegalStateException("JAR of " + clazz + " is not a local file? " + url);
        }
        try {
            return new File(url.toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }
}
