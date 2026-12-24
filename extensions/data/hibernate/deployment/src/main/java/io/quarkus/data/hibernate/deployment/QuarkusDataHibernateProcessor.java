package io.quarkus.data.hibernate.deployment;

import static io.quarkus.data.hibernate.deployment.EntityToPersistenceUnitUtil.determineEntityPersistenceUnits;
import static io.quarkus.security.spi.SecurityTransformerBuildItem.createSecurityTransformer;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;

import org.hibernate.Session;
import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.AnnotationTransformation;
import org.jboss.jandex.AnnotationValue;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.MethodInfo;
import org.jboss.jandex.Type.Kind;

import io.quarkus.arc.deployment.AnnotationsTransformerBuildItem;
import io.quarkus.arc.deployment.UnremovableBeanBuildItem;
import io.quarkus.arc.deployment.ValidationPhaseBuildItem;
import io.quarkus.arc.deployment.staticmethods.InterceptedStaticMethodsTransformersRegisteredBuildItem;
import io.quarkus.arc.processor.BuiltinScope;
import io.quarkus.builder.BuildException;
import io.quarkus.data.hibernate.EntitySwitcher;
import io.quarkus.data.hibernate.RepositorySwitcher;
import io.quarkus.data.hibernate.managed.blocking.BlockingManagedEntity;
import io.quarkus.data.hibernate.managed.reactive.ReactiveManagedEntity;
import io.quarkus.data.hibernate.record.blocking.BlockingRecordEntity;
import io.quarkus.data.hibernate.record.reactive.ReactiveRecordEntity;
import io.quarkus.data.hibernate.runtime.PanacheHibernateRecorder;
import io.quarkus.deployment.ApplicationArchive;
import io.quarkus.deployment.Capabilities;
import io.quarkus.deployment.Capability;
import io.quarkus.deployment.Feature;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.Consume;
import io.quarkus.deployment.annotations.ExecutionTime;
import io.quarkus.deployment.annotations.Record;
import io.quarkus.deployment.builditem.ApplicationArchivesBuildItem;
import io.quarkus.deployment.builditem.BytecodeTransformerBuildItem;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.util.JandexUtil;
import io.quarkus.hibernate.orm.deployment.HibernateOrmProcessor;
import io.quarkus.hibernate.orm.deployment.PersistenceUnitDescriptorBuildItem;
import io.quarkus.hibernate.orm.deployment.spi.AdditionalJpaModelBuildItem;
import io.quarkus.hibernate.orm.deployment.spi.JpaModelPersistenceUnitMappingBuildItem;
import io.quarkus.panache.common.deployment.PanacheMethodCustomizerBuildItem;
import io.quarkus.panache.hibernate.common.deployment.HibernateEnhancersRegisteredBuildItem;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.security.spi.SecuredInterfaceAnnotationBuildItem;
import io.quarkus.security.spi.SecuredTopLevelInterfaceBuildItem;
import io.quarkus.security.spi.SecurityTransformer;
import io.quarkus.security.spi.SecurityTransformerBuildItem;

public final class QuarkusDataHibernateProcessor {

    /**
     * Collection of Jakarta Data annotations for which we create a repository, if they're detected on an inner interface.
     *
     * @see io.quarkus.hibernate.orm.deployment.HibernateOrmProcessor#HIBERNATE_REPOSITORY_ANNOTATIONS
     */
    public static final Set<String> PANACHE_REPOSITORY_ANNOTATIONS = Set.of(
            "jakarta.data.repository.Find",
            "jakarta.data.repository.Query",
            "jakarta.data.repository.Delete",
            "jakarta.data.repository.Insert",
            "jakarta.data.repository.Update",
            "jakarta.data.repository.Save");

    static final DotName DOTNAME_PANACHE_REPOSITORY_SWITCHER = DotName.createSimple(RepositorySwitcher.class.getName());

    static final DotName DOTNAME_PANACHE_MANAGED_BLOCKING_ENTITY = DotName
            .createSimple(BlockingManagedEntity.class.getName());
    static final DotName DOTNAME_PANACHE_MANAGED_REACTIVE_ENTITY = DotName
            .createSimple(ReactiveManagedEntity.class.getName());
    static final DotName DOTNAME_PANACHE_STATELESS_BLOCKING_ENTITY = DotName
            .createSimple(BlockingRecordEntity.class.getName());
    static final DotName DOTNAME_PANACHE_STATELESS_REACTIVE_ENTITY = DotName
            .createSimple(ReactiveRecordEntity.class.getName());
    static final DotName DOTNAME_PANACHE_ENTITY_MARKER = DotName.createSimple(EntitySwitcher.class.getName());

    private static final Set<String> ALL_REPOSITORY_METHOD_ANNOTATIONS;
    static {
        Set<String> set = new HashSet<>(PANACHE_REPOSITORY_ANNOTATIONS);
        HibernateOrmProcessor.HIBERNATE_REPOSITORY_ANNOTATIONS.stream().map(Class::getName).forEach(set::add);
        ALL_REPOSITORY_METHOD_ANNOTATIONS = Set.copyOf(set);
    }

    private static final DotName DOTNAME_SESSION = DotName.createSimple(Session.class.getName());

    private static final DotName DOTNAME_ID = DotName.createSimple(Id.class.getName());

    /**
     * Capabilities of the classic Panache (Panache 1) Hibernate extensions, mapped to their Maven artifact ids.
     * Quarkus Data (Panache Next) replaces these and cannot coexist with them: both register overlapping persistence
     * unit setup. We report the artifact id because that is what a user adds or removes in their build file.
     */
    private static final Map<String, String> CLASSIC_PANACHE_CAPABILITY_ARTIFACTS = Map.of(
            Capability.HIBERNATE_ORM_PANACHE, "quarkus-hibernate-orm-panache",
            Capability.HIBERNATE_ORM_PANACHE_KOTLIN, "quarkus-hibernate-orm-panache-kotlin",
            Capability.HIBERNATE_REACTIVE_PANACHE, "quarkus-hibernate-reactive-panache",
            Capability.HIBERNATE_REACTIVE_PANACHE_KOTLIN, "quarkus-hibernate-reactive-panache-kotlin");

    /**
     * Marker resource written by {@code quarkus-data-processor} in every module it is run on. Must be kept in sync with
     * {@code QuarkusDataHibernateExtension#PROCESSOR_MARKER}.
     */
    public static final String PROCESSOR_MARKER = "META-INF/quarkus-data-processor.marker";

    private static final DotName DOTNAME_JAKARTA_DATA_REPOSITORY = DotName.createSimple("jakarta.data.repository.Repository");

    @BuildStep
    FeatureBuildItem featureBuildItem() {
        return new FeatureBuildItem(Feature.QUARKUS_DATA_HIBERNATE);
    }

    @BuildStep
    void detectClassicPanacheOnClasspath(Capabilities capabilities,
            ValidationPhaseBuildItem validationPhase,
            BuildProducer<ValidationPhaseBuildItem.ValidationErrorBuildItem> validationErrors) {
        // Each classic Panache extension declares a capability in its extension descriptor.
        for (Map.Entry<String, String> classicPanache : CLASSIC_PANACHE_CAPABILITY_ARTIFACTS.entrySet()) {
            if (capabilities.isPresent(classicPanache.getKey())) {
                String classicPanacheArtifact = classicPanache.getValue();
                validationErrors.produce(new ValidationPhaseBuildItem.ValidationErrorBuildItem(new ConfigurationException(
                        "Quarkus Data (Panache Next, '" + Feature.QUARKUS_DATA_HIBERNATE.getName()
                                + "') and classic Panache ('" + classicPanacheArtifact
                                + "') were both detected on the classpath, but they cannot be used together.\n"
                                + "These two data access layers are mutually exclusive: please use only one of them.\n"
                                + "Either migrate your code to Quarkus Data and remove the classic Panache extension(s),"
                                + " or keep classic Panache and remove the Quarkus Data extension(s).")));
                return;
            }
        }
    }

    /**
     * Entities and repositories get code generated at compile time. The plain {@code hibernate-processor} generates
     * code that is not suitable for Quarkus (for example it breaks the lifecycle of stateless sessions), so every archive
     * that contains Quarkus Data entities or repositories must have been compiled with {@code quarkus-data-processor},
     * which leaves a marker resource behind.
     */
    @BuildStep
    void validateQuarkusDataProcessorUsed(QuarkusDataHibernateBuildTimeConfig config,
            ApplicationArchivesBuildItem archives, CombinedIndexBuildItem combinedIndex,
            List<QuarkusDataEntityClassBuildItem> entityClasses,
            BuildProducer<ValidationPhaseBuildItem.ValidationErrorBuildItem> validationErrors) {
        if (config.skipProcessorCheck()) {
            return;
        }
        IndexView index = combinedIndex.getIndex();
        // the classes that the processor generates code for, which we already know about
        Set<ClassInfo> processed = new LinkedHashSet<>();
        for (QuarkusDataEntityClassBuildItem entityClass : entityClasses) {
            processed.add(entityClass.get());
        }
        processed.addAll(index.getAllKnownImplementations(DOTNAME_PANACHE_REPOSITORY_SWITCHER));
        processed.addAll(index.getAllKnownSubinterfaces(DOTNAME_PANACHE_REPOSITORY_SWITCHER));
        for (AnnotationInstance annotation : index.getAnnotations(DOTNAME_JAKARTA_DATA_REPOSITORY)) {
            if (annotation.target() != null && annotation.target().kind() == AnnotationTarget.Kind.CLASS
                    && !isForeignProvider(annotation)) {
                processed.add(annotation.target().asClass());
            }
        }
        // Interfaces that only have annotated methods are not repositories on their own, they only are when they are
        // inner interfaces of an entity or extended by a repository, which is covered above. Other Jakarta Data
        // providers (such as Eclipse JNoSQL) declare such interfaces in their libraries, and they are not ours.
        collectEntityInnerInterfaces(index, (memberClass, implementingBean) -> processed.add(memberClass));
        // one error per archive
        Set<ApplicationArchive> reported = new HashSet<>();
        for (ClassInfo classInfo : processed) {
            // extensions (including Quarkus Data itself) are built by Quarkus with their own set up, see below
            ApplicationArchive archive = archives.containingArchive(classInfo.name());
            if (archive == null || !reported.add(archive)
                    || (archive.getResolvedDependency() != null
                            && archive.getResolvedDependency().isRuntimeExtensionArtifact())
                    || archive.apply(tree -> tree.contains(PROCESSOR_MARKER))) {
                continue;
            }
            validationErrors.produce(new ValidationPhaseBuildItem.ValidationErrorBuildItem(new ConfigurationException(
                    "Class '" + classInfo.name() + "' found in " + describe(archive)
                            + " needs the Quarkus Data annotation processor, but it was not compiled with it.\n"
                            + "The code generated by the plain 'org.hibernate.orm:hibernate-processor' (or no processor at all)"
                            + " is not compatible with Quarkus Data and can fail at run time.\n"
                            + "Please configure 'io.quarkus:quarkus-data-processor' as the annotation processor"
                            + " (for example in the 'annotationProcessorPaths' of the maven-compiler-plugin,"
                            + " or in the 'annotationProcessor' configuration in Gradle) instead of 'hibernate-processor',"
                            + " and rebuild that module, as explained in "
                            + "https://quarkus.io/guides/quarkus-data-hibernate-getting-started.\n"
                            + "If this check is wrong for your application, you can disable it with"
                            + " 'quarkus.data.hibernate.skip-processor-check=true', and please report it at "
                            + "https://github.com/quarkusio/quarkus/issues.")));
        }
    }

    /**
     * Whether a {@code @Repository} explicitly selects a Jakarta Data provider other than Hibernate.
     */
    private static boolean isForeignProvider(AnnotationInstance repositoryAnnotation) {
        AnnotationValue provider = repositoryAnnotation.value("provider");
        if (provider == null) {
            return false;
        }
        String name = provider.asString();
        return !name.isEmpty() && !name.equalsIgnoreCase("Hibernate");
    }

    private static String describe(ApplicationArchive archive) {
        return archive.getKey() != null ? "'" + archive.getKey() + "'" : "the application";
    }

    @BuildStep
    void produceModel(BuildProducer<AdditionalJpaModelBuildItem> models) {
        // only useful for the index resolution: hibernate will register it to be transformed, but BuildMojo
        // only transforms classes from the application jar, so we do our own transforming
        models.produce(
                new AdditionalJpaModelBuildItem(DOTNAME_PANACHE_MANAGED_BLOCKING_ENTITY.toString()));
        models.produce(
                new AdditionalJpaModelBuildItem(DOTNAME_PANACHE_MANAGED_REACTIVE_ENTITY.toString()));
        models.produce(
                new AdditionalJpaModelBuildItem(DOTNAME_PANACHE_STATELESS_BLOCKING_ENTITY.toString()));
        models.produce(
                new AdditionalJpaModelBuildItem(DOTNAME_PANACHE_STATELESS_REACTIVE_ENTITY.toString()));
    }

    @BuildStep
    void addInnerRepositoryInterfacesToJpaModel(CombinedIndexBuildItem index,
            BuildProducer<AdditionalJpaModelBuildItem> quarkusDataModel) {
        collectEntityInnerInterfaces(index.getIndex(),
                (memberClass, implementingBean) -> quarkusDataModel.produce(new AdditionalJpaModelBuildItem(
                        memberClass.name().toString(), Set.of())));
    }

    @BuildStep
    UnremovableBeanBuildItem ensureBeanLookupAvailable() {
        // FIXME: look for mutiny sessions too?
        return new UnremovableBeanBuildItem(new UnremovableBeanBuildItem.BeanTypeExclusion(DOTNAME_SESSION));
    }

    @BuildStep
    void makeQuarkusDataReposApplicationScopedAndUnremovable(
            CombinedIndexBuildItem index,
            BuildProducer<AnnotationsTransformerBuildItem> annotationsTransformer,
            BuildProducer<UnremovableBeanBuildItem> unremovableBeanBuildItems) {
        Set<DotName> repositoryImpls = new HashSet<>();
        collectEntityInnerInterfaces(index.getIndex(),
                (memberClass, implementingBean) -> {
                    if (!implementingBean.isInterface() && !implementingBean.isAbstract()) {
                        repositoryImpls.add(implementingBean.name());
                    }
                });
        for (ClassInfo classInfo : index.getIndex().getAllKnownImplementations(DOTNAME_PANACHE_REPOSITORY_SWITCHER)) {
            if (!classInfo.isInterface() && !classInfo.isAbstract()) {
                repositoryImpls.add(classInfo.name());
            }
        }

        if (repositoryImpls.isEmpty()) {
            return;
        }

        unremovableBeanBuildItems.produce(UnremovableBeanBuildItem.beanTypes(repositoryImpls));
        annotationsTransformer.produce(new AnnotationsTransformerBuildItem(AnnotationTransformation.forClasses()
                .whenClass(c -> repositoryImpls.contains(c.name()))
                .transform(c -> {
                    c.remove(a -> a.name().equals(BuiltinScope.DEPENDENT.getName()));
                    c.add(ApplicationScoped.class);
                })));
    }

    @BuildStep
    void collectEntityClasses(CombinedIndexBuildItem index, BuildProducer<QuarkusDataEntityClassBuildItem> entityClasses) {
        // NOTE: we don't skip abstract/generic entities because they still need accessors
        for (ClassInfo panacheEntityBaseSubclass : index.getIndex().getAllKnownImplementations(DOTNAME_PANACHE_ENTITY_MARKER)) {
            // FIXME: should we really skip PanacheEntity or all MappedSuperClass?
            if (!panacheEntityBaseSubclass.name().equals(DOTNAME_PANACHE_MANAGED_BLOCKING_ENTITY)
                    && !panacheEntityBaseSubclass.name().equals(DOTNAME_PANACHE_MANAGED_REACTIVE_ENTITY)
                    && !panacheEntityBaseSubclass.name().equals(DOTNAME_PANACHE_STATELESS_BLOCKING_ENTITY)
                    && !panacheEntityBaseSubclass.name().equals(DOTNAME_PANACHE_STATELESS_REACTIVE_ENTITY)) {
                entityClasses.produce(new QuarkusDataEntityClassBuildItem(panacheEntityBaseSubclass));
            }
        }
    }

    @BuildStep
    @Consume(HibernateEnhancersRegisteredBuildItem.class)
    @Consume(InterceptedStaticMethodsTransformersRegisteredBuildItem.class)
    void build(
            CombinedIndexBuildItem index,
            BuildProducer<BytecodeTransformerBuildItem> transformers,
            List<QuarkusDataEntityClassBuildItem> entityClasses,
            Optional<JpaModelPersistenceUnitMappingBuildItem> jpaModelPersistenceUnitMapping,
            List<PersistenceUnitDescriptorBuildItem> descriptors,
            List<PanacheMethodCustomizerBuildItem> methodCustomizersBuildItems,
            BuildProducer<EntityToPersistenceUnitBuildItem> entityToPersistenceUnit) {

        Set<String> panacheEntities = new HashSet<>();
        for (ClassInfo classInfo : index.getIndex().getAllKnownImplementations(DOTNAME_PANACHE_REPOSITORY_SWITCHER)) {
            // we don't want to add methods to abstract/generic entities/repositories: they get added to bottom types
            // which can't be either
            if (Modifier.isAbstract(classInfo.flags())
                    || !classInfo.typeParameters().isEmpty())
                continue;
            List<org.jboss.jandex.Type> typeParameters = JandexUtil
                    .resolveTypeParameters(classInfo.name(), DOTNAME_PANACHE_REPOSITORY_SWITCHER, index.getIndex());
            panacheEntities.add(typeParameters.get(0).name().toString());
        }

        Set<String> modelClasses = new HashSet<>();
        for (QuarkusDataEntityClassBuildItem entityClass : entityClasses) {
            String entityClassName = entityClass.get().name().toString();
            modelClasses.add(entityClassName);
        }

        panacheEntities.addAll(modelClasses);

        determineEntityPersistenceUnits(jpaModelPersistenceUnitMapping, descriptors, panacheEntities, "Panache", (e, pu,
                reactivePU) -> entityToPersistenceUnit.produce(new EntityToPersistenceUnitBuildItem(e, pu, reactivePU)));
    }

    @BuildStep
    @Record(ExecutionTime.STATIC_INIT)
    void recordEntityToPersistenceUnit(Optional<JpaModelPersistenceUnitMappingBuildItem> jpaModelPersistenceUnitMapping,
            List<EntityToPersistenceUnitBuildItem> items,
            CombinedIndexBuildItem index,
            PanacheHibernateRecorder recorder,
            Capabilities capabilities) {
        // PU
        Map<String, String> blockingPersistenceUnits = new HashMap<>();
        Map<String, String> reactivePersistenceUnits = new HashMap<>();
        for (EntityToPersistenceUnitBuildItem item : items) {
            if (item.getPersistenceUnitName() != null) {
                blockingPersistenceUnits.put(item.getEntityClass(), item.getPersistenceUnitName());
            }
            if (item.getReactivePersistenceUnitName() != null) {
                reactivePersistenceUnits.put(item.getEntityClass(), item.getReactivePersistenceUnitName());
            }
        }
        recorder.setEntityToPersistenceUnit(blockingPersistenceUnits, reactivePersistenceUnits,
                jpaModelPersistenceUnitMapping.map(JpaModelPersistenceUnitMappingBuildItem::isIncomplete)
                        // This happens if there is no persistence unit, in which case we definitely know this metadata is complete.
                        .orElse(false),
                capabilities.isPresent(Capability.HIBERNATE_REACTIVE));
        // Panache 2 repos
        Map<String, String> repositoryClassesToEntityClasses = new HashMap<>();
        for (ClassInfo classInfo : index.getIndex().getAllKnownImplementations(DOTNAME_PANACHE_REPOSITORY_SWITCHER)) {
            // Only keep concrete classes
            if (classInfo.isInterface() || classInfo.isAbstract()) {
                continue;
            }
            List<org.jboss.jandex.Type> typeParameters = JandexUtil
                    .resolveTypeParameters(classInfo.name(), DOTNAME_PANACHE_REPOSITORY_SWITCHER, index.getIndex());
            if (typeParameters.get(0).kind() == Kind.CLASS) {
                String entityClassName = typeParameters.get(0).name().toString();
                repositoryClassesToEntityClasses.put(classInfo.name().toString(), entityClassName);
            } else {
                throw new RuntimeException("Failed to find entity linked to repository: " + classInfo + ", it appears to be: "
                        + typeParameters.get(0) + " but we don't know what to do with it, it should be an entity type");
            }
        }
        recorder.setRepositoryClassesToEntityClasses(repositoryClassesToEntityClasses);
    }

    @BuildStep
    ValidationPhaseBuildItem.ValidationErrorBuildItem validate(ValidationPhaseBuildItem validationPhase,
            CombinedIndexBuildItem index) throws BuildException {
        // we verify that no ID fields are defined (via @Id) when extending PanacheEntity
        for (AnnotationInstance annotationInstance : index.getIndex().getAnnotations(DOTNAME_ID)) {
            ClassInfo info = JandexUtil.getEnclosingClass(annotationInstance);
            if (JandexUtil.isSubclassOf(index.getIndex(), info, DOTNAME_PANACHE_MANAGED_BLOCKING_ENTITY)
                    || JandexUtil.isSubclassOf(index.getIndex(), info, DOTNAME_PANACHE_MANAGED_REACTIVE_ENTITY)
                    || JandexUtil.isSubclassOf(index.getIndex(), info, DOTNAME_PANACHE_STATELESS_BLOCKING_ENTITY)
                    || JandexUtil.isSubclassOf(index.getIndex(), info, DOTNAME_PANACHE_STATELESS_REACTIVE_ENTITY)) {
                BuildException be = new BuildException("You provide a JPA identifier via @Id inside '" + info.name() +
                        "' but one is already provided by PanacheEntity, " +
                        "your class should extend PanacheEntityBase instead, or use the id provided by PanacheEntity",
                        Collections.emptyList());
                return new ValidationPhaseBuildItem.ValidationErrorBuildItem(be);
            }
        }
        return null;
    }

    @BuildStep
    void registerPanacheRepositoryInterfacesForSecurityScanning(Capabilities capabilities,
            CombinedIndexBuildItem indexBuildItem,
            BuildProducer<SecuredTopLevelInterfaceBuildItem> interfaceBuildItemBuildProducer) {
        // if we had certainty that all known sub-interfaces of the DOTNAME_PANACHE_REPOSITORY_SWITCHER annotations
        // are indexed in all used indexes, we could simply provide one build item, however
        // it is better to provide all known sub-interfaces for we can't be sure that framework classes are indexed
        // e.g. Quarkus Security also uses BeanArchiveIndexBuildItem which currently doesn't find
        // any known sub-interfaces of the DOTNAME_PANACHE_REPOSITORY_SWITCHER
        if (capabilities.isPresent(Capability.SECURITY)) {
            indexBuildItem.getIndex().getAllKnownSubinterfaces(DOTNAME_PANACHE_REPOSITORY_SWITCHER).stream()
                    .map(ClassInfo::name)
                    .map(SecuredTopLevelInterfaceBuildItem::new)
                    .forEach(interfaceBuildItemBuildProducer::produce);
        }
    }

    @BuildStep
    void registerPanacheRepositoryAnnotationsForSecurityScanning(Capabilities capabilities,
            BuildProducer<SecuredInterfaceAnnotationBuildItem> securedInterfaceAnnotationProducer) {
        if (capabilities.isPresent(Capability.SECURITY)) {
            PANACHE_REPOSITORY_ANNOTATIONS.stream()
                    .map(SecuredInterfaceAnnotationBuildItem::ofMethodAnnotation)
                    .forEach(securedInterfaceAnnotationProducer::produce);
        }
    }

    // logic in this method can be verified by commenting out the registerPanacheRepositoryAnnotationsForSecurityScanning
    // build step and running security tests in this module
    @BuildStep
    void validateInnerInterfaceSecurityDetected(CombinedIndexBuildItem combinedIndexBuildItem,
            Optional<SecurityTransformerBuildItem> securityTransformerBuildItem,
            BuildProducer<ValidationPhaseBuildItem.ValidationErrorBuildItem> validationErrorBuildItemBuildProducer,
            Capabilities capabilities) {
        // if there is an interface that does not inherit the DOTNAME_PANACHE_REPOSITORY_SWITCHER
        // while it is considered a Panache repository, like the inner interfaces, we need to consider it for security
        // scanning; right now, such interfaces may only have methods annotated with either Jakarta Data annotations
        // like these we hardcoded in the PANACHE_REPOSITORY_ANNOTATIONS or Hibernate annotations like these
        // defined in the HIBERNATE_REPOSITORY_ANNOTATIONS; however, we cannot just hope that if a new annotation is
        // added, we will remember to add it to the PANACHE_REPOSITORY_ANNOTATIONS collection, hence here we validate
        // that all the security annotations were detected
        if (capabilities.isPresent(Capability.SECURITY)) {
            var index = combinedIndexBuildItem.getIndex(); // if it works for the combined index, it will work for other
            SecurityTransformer securityTransformer = createSecurityTransformer(index, securityTransformerBuildItem);
            Map<ClassInfo, List<ClassInfo>> innerInterfaceToImplBean = new HashMap<>();
            collectEntityInnerInterfaces(index, (innerInterface, implBean) -> innerInterfaceToImplBean
                    .computeIfAbsent(innerInterface, k -> new ArrayList<>()).add(implBean));
            for (Map.Entry<ClassInfo, List<ClassInfo>> entry : innerInterfaceToImplBean.entrySet()) {
                ClassInfo innerInterface = entry.getKey();
                List<ClassInfo> implBeans = entry.getValue();
                boolean hasSecurityAnnotation = securityTransformer.hasSecurityAnnotation(innerInterface);
                if (hasSecurityAnnotation) {
                    implBeansLoop: for (ClassInfo implBean : implBeans) {
                        // Quarkus has method level security (with special, but unrelated exceptions), hence what
                        // is actually secured are impl. methods; we would need to check that each implemented method
                        // was secured; however, matching the interface method with impl. can get tricky;
                        // we can safely assume that when at least one method is secured, the interface was scanned
                        for (MethodInfo implBeanMethod : implBean.methods()) {
                            if (securityTransformer.hasSecurityAnnotation(implBeanMethod)) {
                                continue implBeansLoop;
                            }
                        }
                        var be = new BuildException("Security annotation is placed on the '" + innerInterface.name()
                                + "', however its implementation '" + implBean.name()
                                + "' is not secured. Please report Quarkus issue");
                        validationErrorBuildItemBuildProducer
                                .produce(new ValidationPhaseBuildItem.ValidationErrorBuildItem(be));
                        return;
                    }
                } else {
                    for (MethodInfo method : innerInterface.methods()) {
                        hasSecurityAnnotation = securityTransformer.hasSecurityAnnotation(method);
                        if (hasSecurityAnnotation) {
                            implBeanLoop: for (ClassInfo implBean : implBeans) {
                                // asserts that each impl. has 1+ same-named methods and at least one of them is secured;
                                // to keep this simple, this doesn't match full name + param types, because as long
                                // as at least one security annotation is detected, the whole class will be scanned
                                // for security annotations;
                                // basically we verify that the inner interface was scanned, but we need to do it for
                                // each impl. since some impl. may be detected for other reasons (like other interface)
                                for (MethodInfo methodInfo : implBean.methods()) {
                                    if (methodInfo.name().equals(method.name())
                                            && securityTransformer.hasSecurityAnnotation(methodInfo)) {
                                        continue implBeanLoop;
                                    }
                                }
                                var be = new BuildException("Security annotation is placed on the '"
                                        + innerInterface.name() + "#" + method.name() + "' method, but implementing class '"
                                        + implBean.name() + "' has no secured method with name '" + method.name()
                                        + "'. Please report Quarkus issue");
                                validationErrorBuildItemBuildProducer
                                        .produce(new ValidationPhaseBuildItem.ValidationErrorBuildItem(be));
                                return;
                            }
                            break; // one method was detected for each interface - the implementations were scanned
                        }
                    }
                }
            }
        }
    }

    private static void collectEntityInnerInterfaces(IndexView index,
            BiConsumer<ClassInfo, ClassInfo> implementingBeanConsumer) {
        for (AnnotationInstance annotation : index.getAnnotations(Entity.class)) {
            AnnotationTarget target = annotation.target();
            if (target.kind() != AnnotationTarget.Kind.CLASS) {
                continue;
            }
            ClassInfo entityClass = target.asClass();
            // find its member interfaces that are Panache repository types
            for (DotName memberClassName : entityClass.memberClasses()) {
                ClassInfo memberClass = index.getClassByName(memberClassName);
                if (!memberClass.isInterface()) {
                    continue;
                }
                if (!isPanacheRepositoryInterface(memberClass, index)) {
                    continue;
                }
                for (ClassInfo implementingBean : index.getAllKnownImplementations(memberClassName)) {
                    implementingBeanConsumer.accept(memberClass, implementingBean);
                }
            }
        }
    }

    private static boolean isPanacheRepositoryInterface(ClassInfo interfaceClass, IndexView index) {
        if (index.getAllKnownSubinterfaces(DOTNAME_PANACHE_REPOSITORY_SWITCHER).contains(interfaceClass)) {
            return true;
        }
        for (MethodInfo method : interfaceClass.methods()) {
            for (AnnotationInstance annotation : method.annotations()) {
                if (ALL_REPOSITORY_METHOD_ANNOTATIONS.contains(annotation.name().toString())) {
                    return true;
                }
            }
        }
        return false;
    }
}
