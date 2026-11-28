package io.quarkus.spiffe.client.deployment;

import static io.quarkus.spiffe.svid.x509.X509Svid.SAME_TRUST_DOMAIN;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Singleton;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.IndexView;

import io.quarkus.arc.deployment.GeneratedBeanBuildItem;
import io.quarkus.arc.deployment.GeneratedBeanGizmo2Adaptor;
import io.quarkus.arc.deployment.SyntheticBeanBuildItem;
import io.quarkus.builder.item.MultiBuildItem;
import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.Capabilities;
import io.quarkus.deployment.Capability;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.AdditionalIndexedClassesBuildItem;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.ServiceStartBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ConstantBootstrapBuildItem;
import io.quarkus.gizmo2.Const;
import io.quarkus.gizmo2.Gizmo;
import io.quarkus.gizmo2.desc.ConstructorDesc;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.spiffe.client.SpiffeClient;
import io.quarkus.spiffe.client.SpiffeConnectionException;
import io.quarkus.spiffe.client.runtime.internal.SpiffeClientConfig;
import io.quarkus.spiffe.client.runtime.internal.SpiffeClientImpl;
import io.quarkus.spiffe.client.runtime.internal.SpiffeValidator;
import io.quarkus.spiffe.client.runtime.internal.tls.SpiffeTlsStoreProvider;
import io.quarkus.spiffe.svid.jwt.JwtSvidClient;
import io.quarkus.spiffe.svid.x509.X509Svid;
import io.quarkus.spiffe.svid.x509.X509SvidClient;
import io.quarkus.tls.TlsConfigurationRegistry;
import io.smallrye.common.annotation.Identifier;
import io.vertx.core.Vertx;

final class SpiffeClientProcessor {

    // TlsConfig.DEFAULT_NAME and TlsConfig.JAVA_NET_SSL_TLS_CONFIGURATION_NAME of the TLS registry runtime
    private static final Set<String> RESERVED_TLS_CONFIGURATION_NAMES = Set.of("<default>", "javax.net.ssl");
    static final String FEATURE = "spiffe-client";

    @BuildStep
    FeatureBuildItem feature() {
        return new FeatureBuildItem(FEATURE);
    }

    @BuildStep(onlyIf = SpiffeClientEnabled.class)
    AdditionalIndexedClassesBuildItem indexX509SvidAnnotation() {
        // the annotation lives in the runtime API module, which is not indexed; Jandex needs the annotation definition
        // to resolve the @Repeatable container when the @X509Svid instances are collected from the combined index
        return new AdditionalIndexedClassesBuildItem(X509Svid.class.getName(), X509Svid.List.class.getName());
    }

    @BuildStep(onlyIf = SpiffeClientEnabled.class)
    List<X509SvidDeclarationBuildItem> collectX509SvidDeclarations(CombinedIndexBuildItem combinedIndexBuildItem,
            Capabilities capabilities) {
        IndexView index = combinedIndexBuildItem.getIndex();
        Collection<AnnotationInstance> x509SvidInstances = index.getAnnotationsWithRepeatable(X509Svid.class, index);
        if (x509SvidInstances.isEmpty()) {
            return List.of();
        }
        if (capabilities.isMissing(Capability.TLS_REGISTRY)) {
            throw new ConfigurationException(
                    "@" + X509Svid.class.getSimpleName() + " requires the TLS registry extension (quarkus-tls-registry)");
        }
        List<X509SvidDeclarationBuildItem> declarations = new ArrayList<>();
        Set<String> tlsConfigurationNames = new HashSet<>();
        Map<String, String> tlsConfigurationNameBySpiffeId = new HashMap<>();
        for (AnnotationInstance annotationInstance : x509SvidInstances) {
            String tlsConfigurationName = annotationInstance.value("tls").asString();
            if (tlsConfigurationName.isBlank()) {
                throw new ConfigurationException("The 'tls' attribute of the @" + X509Svid.class.getSimpleName()
                        + " annotation on " + annotationInstance.target() + " must not be blank");
            }
            if (RESERVED_TLS_CONFIGURATION_NAMES.contains(tlsConfigurationName)) {
                throw new ConfigurationException("The TLS configuration name '" + tlsConfigurationName + "' of the @"
                        + X509Svid.class.getSimpleName() + " annotation on " + annotationInstance.target()
                        + " is reserved by the TLS registry");
            }
            if (!tlsConfigurationNames.add(tlsConfigurationName)) {
                throw new ConfigurationException("The TLS configuration '" + tlsConfigurationName + "' is declared by more"
                        + " than one @" + X509Svid.class.getSimpleName() + " annotation, the names must be unique");
            }
            String spiffeId = annotationInstance.valueWithDefault(index, "spiffeId").asString();
            if (spiffeId == null) {
                spiffeId = SAME_TRUST_DOMAIN;
            }
            validateSpiffeIdAvailableAtBuildTime(tlsConfigurationName, spiffeId, tlsConfigurationNameBySpiffeId);
            declarations.add(new X509SvidDeclarationBuildItem(tlsConfigurationName, spiffeId));
        }
        return declarations;
    }

    @BuildStep(onlyIf = SpiffeClientEnabled.class)
    SyntheticBeanBuildItem createSpiffeClient(ServiceRegistrar serviceRegistrar) {
        serviceRegistrar
                .forService(SpiffeClient.class)
                .atPhase(Phase.INFRASTRUCTURE)
                .require(Vertx.class)
                .require(SpiffeClientConfig.class)
                .onStart((ctx, vertx, config) -> {
                    SpiffeClientImpl spiffeClient = new SpiffeClientImpl(config, vertx);
                    ctx.onStop(spiffeClient::close);
                    return spiffeClient;
                });
        return SyntheticBeanBuildItem.configure(SpiffeClient.class)
                .types(JwtSvidClient.class, X509SvidClient.class)
                .serviceValue(SpiffeClient.class)
                .scope(ApplicationScoped.class)
                .unremovable()
                .setRuntimeInit()
                .done();
    }

    @BuildStep(onlyIf = SpiffeClientEnabled.class)
    void fetchX509Svid(List<X509SvidDeclarationBuildItem> declarations, ServiceRegistrar serviceRegistrar) {
        if (declarations.isEmpty()) {
            return;
        }
        Set<String> tlsConfigurationNames = tlsConfigurationNames(declarations);
        serviceRegistrar
                .forService("io.quarkus.spiffe.client.fetch-x509-svid")
                .atPhase(Phase.INFRASTRUCTURE)
                .require(Vertx.class)
                .require(SpiffeClientConfig.class)
                .require(SpiffeClient.class)
                // the TLS registry only starts once this service has the first X.509-SVID
                .before(TlsConfigurationRegistry.class)
                .onStartAsync((ctx, vertx, config, spiffeClient) -> SpiffeTlsStoreProvider.start(vertx,
                        config.x509Svid().refreshPeriod(), ctx::onStop, ctx::startComplete, ctx::startFailed, spiffeClient,
                        tlsConfigurationNames));
    }

    @BuildStep(onlyIf = SpiffeClientEnabled.class)
    ServiceStartBuildItem validateTlsConfigurations(List<X509SvidDeclarationBuildItem> declarations,
            ServiceRegistrar serviceRegistrar) {
        if (declarations.isEmpty()) {
            return null;
        }
        Set<String> tlsConfigurationNames = tlsConfigurationNames(declarations);
        serviceRegistrar
                .forService("io.quarkus.spiffe.client.validate-tls-configurations")
                .atPhase(Phase.INFRASTRUCTURE)
                .require(TlsConfigurationRegistry.class)
                .before("io.quarkus.arc.startup-event")
                .onStart((ctx, registry) -> SpiffeTlsStoreProvider.validate(registry, tlsConfigurationNames));
        return new ServiceStartBuildItem(FEATURE);
    }

    private static Set<String> tlsConfigurationNames(List<X509SvidDeclarationBuildItem> declarations) {
        return declarations.stream().map(declaration -> declaration.tlsConfigurationName)
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Generates per declaration a store provider bean the TLS registry discovers by its qualifier:
     *
     * <pre>
     * &#64;Singleton
     * &#64;Identifier("keycloak")
     * final class SpiffeTlsStoreProvider_keycloak_1a2b3c4d extends SpiffeTlsStoreProvider {
     *     public SpiffeTlsStoreProvider_keycloak_1a2b3c4d() {
     *         super("keycloak", "spiffe://example.org/keycloak");
     *     }
     * }
     * </pre>
     *
     * A synthetic bean would not do, the registry collects the provider names at bean discovery, before synthetic beans
     * exist.
     */
    @BuildStep(onlyIf = SpiffeClientEnabled.class)
    void generateTlsStoreProviderBeans(List<X509SvidDeclarationBuildItem> declarations,
            BuildProducer<GeneratedBeanBuildItem> generatedBeans,
            BuildProducer<ConstantBootstrapBuildItem> constantBootstraps) {
        if (declarations.isEmpty()) {
            return;
        }
        Gizmo gizmo = Gizmo.create(new GeneratedBeanGizmo2Adaptor(generatedBeans, constantBootstraps));
        ConstructorDesc providerConstructor = ConstructorDesc.of(SpiffeTlsStoreProvider.class, String.class, String.class);
        for (X509SvidDeclarationBuildItem declaration : declarations) {
            gizmo.class_(providerBeanClassName(declaration.tlsConfigurationName), cc -> {
                cc.final_();
                cc.extends_(SpiffeTlsStoreProvider.class);
                cc.addAnnotation(Singleton.class);
                cc.addAnnotation(Identifier.class, ac -> ac.add("value", declaration.tlsConfigurationName));
                cc.constructor(constructor -> {
                    constructor.public_();
                    constructor.body(bc -> {
                        bc.invokeSpecial(providerConstructor, cc.this_(), Const.of(declaration.tlsConfigurationName),
                                Const.of(declaration.spiffeId));
                        bc.return_();
                    });
                });
            });
        }
    }

    private static String providerBeanClassName(String tlsConfigurationName) {
        // the sanitized name keeps stack traces readable, the digest keeps the class name unique
        return SpiffeTlsStoreProvider.class.getName() + "_" + tlsConfigurationName.replaceAll("[^A-Za-z0-9_]", "_") + "_"
                + HexFormat.of().formatHex(sha256(tlsConfigurationName), 0, 8);
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void validateSpiffeIdAvailableAtBuildTime(String tlsConfigurationName, String spiffeId,
            Map<String, String> tlsConfigurationNameBySpiffeId) {
        if (spiffeId.contains("${")) {
            // expanded and validated at runtime by SpiffeTlsStoreProvider
            return;
        }
        if (!SAME_TRUST_DOMAIN.equals(spiffeId)) {
            try {
                SpiffeValidator.validateSpiffeId(spiffeId);
            } catch (SpiffeConnectionException e) {
                throw new ConfigurationException("Invalid peer SPIFFE ID '" + spiffeId + "' of the TLS configuration '"
                        + tlsConfigurationName + "': " + e.getMessage(), e);
            }
        }
        String otherTlsConfigurationName = tlsConfigurationNameBySpiffeId.putIfAbsent(spiffeId, tlsConfigurationName);
        if (otherTlsConfigurationName != null) {
            String peer = SAME_TRUST_DOMAIN.equals(spiffeId) ? "any workload of the trust domain"
                    : "the SPIFFE ID '" + spiffeId + "'";
            throw new ConfigurationException("The TLS configurations '" + otherTlsConfigurationName + "' and '"
                    + tlsConfigurationName + "' both authorize " + peer + ", each @" + X509Svid.class.getSimpleName()
                    + " declaration must authorize a different peer");
        }
    }

    private static final class X509SvidDeclarationBuildItem extends MultiBuildItem {

        final String tlsConfigurationName;
        final String spiffeId;

        X509SvidDeclarationBuildItem(String tlsConfigurationName, String spiffeId) {
            this.tlsConfigurationName = tlsConfigurationName;
            this.spiffeId = spiffeId;
        }
    }

    static final class SpiffeClientEnabled implements BooleanSupplier {

        private final boolean enabled;

        SpiffeClientEnabled(SpiffeClientBuildTimeConfig config) {
            this.enabled = config.enabled();
        }

        @Override
        public boolean getAsBoolean() {
            return enabled;
        }
    }
}
