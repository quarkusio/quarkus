package io.quarkus.kubernetes.client.deployment;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.Type;
import org.jboss.logging.Logger;

import io.fabric8.kubernetes.api.builder.VisitableBuilder;
import io.fabric8.kubernetes.api.model.AnyType;
import io.fabric8.kubernetes.api.model.IntOrString;
import io.fabric8.kubernetes.api.model.KubernetesResource;
import io.fabric8.kubernetes.api.model.KubernetesResourceList;
import io.fabric8.kubernetes.client.Config;
import io.fabric8.kubernetes.client.CustomResource;
import io.fabric8.kubernetes.client.VersionInfo;
import io.fabric8.kubernetes.client.Watcher;
import io.fabric8.kubernetes.client.extension.ExtensionAdapter;
import io.fabric8.kubernetes.client.http.HttpClient;
import io.fabric8.kubernetes.client.impl.KubernetesClientImpl;
import io.fabric8.kubernetes.client.utils.OpenIDConnectionUtils;
import io.fabric8.kubernetes.internal.KubernetesDeserializer;
import io.fabric8.kubernetes.model.jackson.UnwrappedTypeResolverBuilder;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.bootstrap.classloading.ClassPathElement;
import io.quarkus.bootstrap.classloading.QuarkusClassLoader;
import io.quarkus.deployment.Capabilities;
import io.quarkus.deployment.Capability;
import io.quarkus.deployment.Feature;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.ApplicationIndexBuildItem;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.builditem.ExtensionSslNativeSupportBuildItem;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.RemovedResourceBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveHierarchyBuildItem;
import io.quarkus.deployment.builditem.nativeimage.RuntimeInitializedClassBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ServiceProviderBuildItem;
import io.quarkus.deployment.util.JandexUtil;
import io.quarkus.jackson.deployment.IgnoreJsonDeserializeClassBuildItem;
import io.quarkus.kubernetes.client.runtime.KubernetesClientObjectMapperProducer;
import io.quarkus.kubernetes.client.runtime.KubernetesClientProducer;
import io.quarkus.kubernetes.client.runtime.KubernetesConfigProducer;
import io.quarkus.kubernetes.client.runtime.KubernetesSerializationProducer;
import io.quarkus.kubernetes.client.runtime.internal.KubernetesClientBuildTimeConfig;
import io.quarkus.kubernetes.client.spi.KubernetesClientCapabilityBuildItem;
import io.quarkus.maven.dependency.ArtifactKey;

public class KubernetesClientProcessor {

    private static final Logger log = Logger.getLogger(KubernetesClientProcessor.class.getName());
    private static final DotName WATCHER = DotName.createSimple(Watcher.class.getName());
    private static final DotName RESOURCE_EVENT_HANDLER = DotName
            .createSimple(io.fabric8.kubernetes.client.informers.ResourceEventHandler.class.getName());
    private static final DotName KUBERNETES_RESOURCE = DotName.createSimple(KubernetesResource.class.getName());
    private static final DotName KUBERNETES_RESOURCE_LIST = DotName
            .createSimple(KubernetesResourceList.class.getName());
    private static final DotName VISITABLE_BUILDER = DotName.createSimple(VisitableBuilder.class.getName());
    private static final DotName CUSTOM_RESOURCE = DotName.createSimple(CustomResource.class.getName());

    private static final String[] EMPTY_STRINGS_ARRAY = new String[0];
    private static final ArtifactKey K8S_CLIENT_VERTX5_ARTIFACT_KEY = ArtifactKey.of("io.fabric8",
            "kubernetes-httpclient-vertx-5");
    private static final String HTTP_CLIENT_FACTORY_SERVICE_NAME = "META-INF/services/io.fabric8.kubernetes.client.http.HttpClient$Factory";

    @BuildStep
    public void registerBeanProducers(BuildProducer<AdditionalBeanBuildItem> additionalBeanBuildItemBuildItem,
            Capabilities capabilities) {
        additionalBeanBuildItemBuildItem
                .produce(AdditionalBeanBuildItem.unremovableOf(KubernetesClientObjectMapperProducer.class));
        additionalBeanBuildItemBuildItem.produce(AdditionalBeanBuildItem.unremovableOf(KubernetesSerializationProducer.class));
        // wire up the Config bean support
        additionalBeanBuildItemBuildItem.produce(AdditionalBeanBuildItem.unremovableOf(KubernetesConfigProducer.class));
        // do not register our client producer if the openshift client is present, because it provides it too
        if (capabilities.isMissing(Capability.OPENSHIFT_CLIENT)) {
            // wire up the KubernetesClient bean support
            additionalBeanBuildItemBuildItem.produce(AdditionalBeanBuildItem.unremovableOf(KubernetesClientProducer.class));
        }
    }

    @BuildStep
    public void nativeImageSupport(BuildProducer<RuntimeInitializedClassBuildItem> runtimeInitializedClassProducer) {
        runtimeInitializedClassProducer
                .produce(new RuntimeInitializedClassBuildItem(io.fabric8.kubernetes.client.utils.Utils.class.getName()));
    }

    @BuildStep
    void unregisterVertHttpClient(BuildProducer<RemovedResourceBuildItem> producer) {
        // Exclude VertxHttpClientFactory in favour of QuarkusHttpClientFactory
        if (isVertxHttpClientFactoryPresentAtRuntime()) {
            producer.produce(new RemovedResourceBuildItem(K8S_CLIENT_VERTX5_ARTIFACT_KEY,
                    Collections.singleton(HTTP_CLIENT_FACTORY_SERVICE_NAME)));
        }
    }

    private boolean isVertxHttpClientFactoryPresentAtRuntime() {
        List<ClassPathElement> classPathElements = QuarkusClassLoader
                .getElements(HTTP_CLIENT_FACTORY_SERVICE_NAME, false);
        for (ClassPathElement classPathElement : classPathElements) {
            if (classPathElement.isRuntime() && classPathElement.getDependencyKey()
                    .equals(K8S_CLIENT_VERTX5_ARTIFACT_KEY)) {
                return true;
            }
        }

        return false;
    }

    @BuildStep
    public void process(ApplicationIndexBuildItem applicationIndex, CombinedIndexBuildItem combinedIndexBuildItem,
            KubernetesClientBuildTimeConfig kubernetesClientBuildTimeConfig,
            BuildProducer<ExtensionSslNativeSupportBuildItem> sslNativeSupport,
            BuildProducer<FeatureBuildItem> featureProducer,
            BuildProducer<ReflectiveClassBuildItem> reflectiveClasses,
            BuildProducer<ReflectiveHierarchyBuildItem> reflectiveHierarchies,
            BuildProducer<IgnoreJsonDeserializeClassBuildItem> ignoredJsonDeserializationClasses,
            BuildProducer<ServiceProviderBuildItem> serviceProviderProducer,
            BuildProducer<KubernetesClientCapabilityBuildItem> kubernetesClientCapabilityProducer) {

        featureProducer.produce(new FeatureBuildItem(Feature.KUBERNETES_CLIENT));

        kubernetesClientCapabilityProducer
                .produce(new KubernetesClientCapabilityBuildItem(kubernetesClientBuildTimeConfig.generateRbac()));

        // register fully (and not weakly) for reflection watchers, informers and custom resources
        final Set<DotName> watchedClasses = new HashSet<>();
        final var appIndex = applicationIndex.getIndex();
        final var fullIndex = combinedIndexBuildItem.getIndex();
        findWatchedClasses(WATCHER, watchedClasses, 1, true, appIndex, fullIndex);
        findWatchedClasses(RESOURCE_EVENT_HANDLER, watchedClasses, 1, true, appIndex, fullIndex);
        // in the case of CustomResources, we want to search the full index to also take into account additional
        // dependencies that might not be in the application index, the most common use case being the model classes
        // being defined in a separate module for reuse and indexed separately, which would cause the CustomResource
        // implementations to not appear in the application index
        findWatchedClasses(CUSTOM_RESOURCE, watchedClasses, 2, false, fullIndex, fullIndex);

        Predicate<DotName> reflectionIgnorePredicate = ReflectiveHierarchyBuildItem.DefaultIgnoreTypePredicate.INSTANCE;
        for (DotName className : watchedClasses) {
            if (reflectionIgnorePredicate.test(className)) {
                continue;
            }
            final ClassInfo watchedClass = fullIndex.getClassByName(className);
            if (watchedClass == null) {
                log.warnv("Unable to lookup class: {0}", className);
            } else {
                reflectiveHierarchies
                        .produce(ReflectiveHierarchyBuildItem
                                .builder(className)
                                .ignoreTypePredicate(reflectionIgnorePredicate)
                                .source(getClass().getSimpleName() + " > " + className)
                                .build());
            }
        }

        Collection<ClassInfo> kubernetesResourceImpls = fullIndex.getAllKnownImplementations(KUBERNETES_RESOURCE);
        Collection<ClassInfo> kubernetesResourceListImpls = fullIndex.getAllKnownImplementations(KUBERNETES_RESOURCE_LIST);
        Collection<ClassInfo> visitableBuilderImpls = fullIndex.getAllKnownImplementations(VISITABLE_BUILDER);

        // default sizes determined experimentally - these are only set in order to prevent continuous expansion of the array list
        int defSize = kubernetesResourceImpls.size() + kubernetesResourceListImpls.size() + visitableBuilderImpls.size();
        List<String> withFieldsRegistration = new ArrayList<>(defSize);
        List<DotName> ignoreJsonDeserialization = new ArrayList<>(defSize);

        populateReflectionRegistrationLists(kubernetesResourceImpls, watchedClasses, ignoreJsonDeserialization,
                withFieldsRegistration);
        populateReflectionRegistrationLists(kubernetesResourceListImpls, watchedClasses, ignoreJsonDeserialization,
                withFieldsRegistration);
        populateReflectionRegistrationLists(visitableBuilderImpls, watchedClasses, ignoreJsonDeserialization,
                withFieldsRegistration);

        if (!withFieldsRegistration.isEmpty()) {
            reflectiveClasses.produce(ReflectiveClassBuildItem
                    .builder(withFieldsRegistration.toArray(EMPTY_STRINGS_ARRAY))
                    .reason(getClass().getName())
                    .weak().methods().fields()
                    .build());
        }

        ignoredJsonDeserializationClasses.produce(new IgnoreJsonDeserializeClassBuildItem(ignoreJsonDeserialization));

        // we also ignore some classes that are annotated with @JsonDeserialize that would force the registration of the entire model
        ignoredJsonDeserializationClasses.produce(new IgnoreJsonDeserializeClassBuildItem(KUBERNETES_RESOURCE_LIST));
        ignoredJsonDeserializationClasses.produce(new IgnoreJsonDeserializeClassBuildItem(KUBERNETES_RESOURCE));

        final String[] deserializerClasses = fullIndex
                .getAllKnownSubclasses(DotName.createSimple("tools.jackson.databind.ValueDeserializer"))
                .stream()
                .map(c -> c.name().toString())
                .filter(s -> s.startsWith("io.fabric8.kubernetes"))
                .toArray(String[]::new);
        reflectiveClasses.produce(ReflectiveClassBuildItem.builder(deserializerClasses)
                .reason(getClass().getName())
                .methods().build());

        final String[] serializerClasses = fullIndex
                .getAllKnownSubclasses(DotName.createSimple("tools.jackson.databind.ValueSerializer"))
                .stream()
                .map(c -> c.name().toString())
                .filter(s -> s.startsWith("io.fabric8.kubernetes"))
                .toArray(String[]::new);
        reflectiveClasses.produce(ReflectiveClassBuildItem.builder(serializerClasses)
                .reason(getClass().getName())
                .methods().build());

        reflectiveClasses.produce(
                ReflectiveClassBuildItem.builder(KubernetesClientImpl.class, VersionInfo.class)
                        .reason(getClass().getName())
                        .methods().fields().build());
        reflectiveClasses.produce(ReflectiveClassBuildItem
                .builder(AnyType.class, IntOrString.class, KubernetesDeserializer.class,
                        UnwrappedTypeResolverBuilder.class)
                .reason(getClass().getName())
                .methods().build());

        // exec credentials support
        reflectiveClasses
                .produce(ReflectiveClassBuildItem.builder(Config.ExecCredential.class,
                        Config.ExecCredentialSpec.class,
                        Config.ExecCredentialStatus.class)
                        .reason(getClass().getName())
                        .methods().fields().build());
        // OpenID support
        reflectiveClasses
                .produce(ReflectiveClassBuildItem.builder(OpenIDConnectionUtils.OpenIdConfiguration.class,
                        OpenIDConnectionUtils.OAuthToken.class)
                        .reason(getClass().getName())
                        .methods().fields().build());

        if (log.isDebugEnabled()) {
            final String watchedClassNames = watchedClasses
                    .stream().map(Object::toString)
                    .sorted()
                    .collect(Collectors.joining("\n"));
            log.debugv("Watched Classes:\n{0}", watchedClassNames);
            List<String> modelClasses = new ArrayList<>(withFieldsRegistration.size());
            modelClasses.addAll(withFieldsRegistration);
            Collections.sort(modelClasses);
            log.debugv("Model Classes:\n{0}", String.join("\n", modelClasses));
        }

        // Register all HttpClient implementations
        serviceProviderProducer.produce(ServiceProviderBuildItem.allProvidersFromClassPath(HttpClient.Factory.class.getName()));
        // Register all KubernetesResource providers (needed for the KubernetesDeserializer)
        serviceProviderProducer.produce(ServiceProviderBuildItem.allProvidersFromClassPath(KubernetesResource.class.getName()));
        // Register all KubernetesClient extensions
        serviceProviderProducer.produce(ServiceProviderBuildItem.allProvidersFromClassPath(ExtensionAdapter.class.getName()));

        // Enable SSL support by default
        sslNativeSupport.produce(new ExtensionSslNativeSupportBuildItem(Feature.KUBERNETES_CLIENT));
    }

    private static void populateReflectionRegistrationLists(Collection<ClassInfo> kubernetesResourceImpls,
            Set<DotName> watchedClasses,
            List<DotName> ignoredJsonDeserializationClasses,
            List<String> withFieldsRegistration) {
        for (ClassInfo resource : kubernetesResourceImpls) {
            // we need to make sure that the Jackson extension does not try to fully
            // register the model classes since we are going to register them weakly
            ignoredJsonDeserializationClasses.add(resource.name());
            if (!watchedClasses.contains(resource.name())) {
                withFieldsRegistration.add(resource.name().toString());
            }
        }
    }

    private void findWatchedClasses(final DotName implementedOrExtendedClass,
            final Set<DotName> watchedClasses, final int expectedGenericTypeCardinality, boolean isTargetClassAnInterface,
            IndexView targetIndex,
            IndexView fullIndex) {

        final var implementors = isTargetClassAnInterface ? targetIndex.getAllKnownImplementations(implementedOrExtendedClass)
                : targetIndex.getAllKnownSubclasses(implementedOrExtendedClass);
        implementors.forEach(c -> {
            try {
                final List<Type> watcherGenericTypes = JandexUtil.resolveTypeParameters(c.name(), implementedOrExtendedClass,
                        fullIndex);
                if (!isTargetClassAnInterface) {
                    // add the class itself: for example, in the case of CustomResource, we want to
                    // register the class that extends CustomResource in addition to its type parameters
                    watchedClasses.add(c.name());
                }
                if (watcherGenericTypes.size() == expectedGenericTypeCardinality) {
                    watcherGenericTypes.forEach(t -> watchedClasses.add(t.name()));
                }
            } catch (IllegalArgumentException ignored) {
                // when the class has no subclasses and we were not able to determine the generic types,
                // it's likely that the class might be able to get deserialized
                if (targetIndex.getAllKnownSubclasses(c.name()).isEmpty()) {
                    log.warnv("{0} '{1}' will most likely not work correctly in native mode. " +
                            "Consider specifying the generic type of '{2}' that this class handles. "
                            +
                            "See https://quarkus.io/guides/kubernetes-client#note-on-generic-types for more details",
                            implementedOrExtendedClass.local(), c.name(), implementedOrExtendedClass);
                }
            }
        });
    }

}
