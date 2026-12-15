package io.quarkus.stork.deployment;

import static java.util.Arrays.asList;

import org.jboss.jandex.DotName;
import org.jboss.logging.Logger;

import io.quarkus.arc.ArcContainer;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.arc.deployment.SyntheticBeansRuntimeInitBuildItem;
import io.quarkus.arc.deployment.UnremovableBeanBuildItem;
import io.quarkus.bootstrap.classloading.QuarkusClassLoader;
import io.quarkus.builder.item.EmptyBuildItem;
import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.Capabilities;
import io.quarkus.deployment.Capability;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.Consume;
import io.quarkus.deployment.annotations.Produce;
import io.quarkus.deployment.builditem.ServiceStartBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ServiceProviderBuildItem;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.stork.QuarkusServiceDiscoveryLoader;
import io.quarkus.stork.SmallRyeStorkRecorder;
import io.quarkus.stork.SmallRyeStorkRegistrationRecorder;
import io.quarkus.stork.StorkConfigProvider;
import io.quarkus.stork.StorkConfiguration;
import io.quarkus.stork.StorkRegistrarConfigRecorder;
import io.quarkus.stork.deployment.builditem.StorkInitializedBuildItem;
import io.quarkus.stork.deployment.builditem.StorkRegistrationConfigReadyBuildItem;
import io.smallrye.config.Config;
import io.smallrye.stork.Stork;
import io.smallrye.stork.spi.LoadBalancerProvider;
import io.smallrye.stork.spi.ServiceDiscoveryProvider;
import io.smallrye.stork.spi.ServiceRegistrarProvider;
import io.smallrye.stork.spi.internal.LoadBalancerLoader;
import io.smallrye.stork.spi.internal.ServiceDiscoveryLoader;
import io.smallrye.stork.spi.internal.ServiceRegistrarLoader;
import io.vertx.core.Vertx;

public class SmallRyeStorkProcessor {

    private static final String KUBERNETES_SERVICE_DISCOVERY_PROVIDER = "io.smallrye.stork.servicediscovery.kubernetes.KubernetesServiceDiscoveryProvider";
    private static final String CONSUL_SERVICE_DISCOVERY_PROVIDER = "io.smallrye.stork.servicediscovery.consul.ConsulServiceDiscoveryProvider";
    private static final String CONSUL_SERVICE_REGISTRAR_PROVIDER = "io.smallrye.stork.serviceregistration.consul.ConsulServiceRegistrarProvider";
    private static final String EUREKA_SERVICE_REGISTRAR_PROVIDER = "io.smallrye.stork.serviceregistration.eureka.EurekaServiceRegistrarProvider";
    private static final String STATIC_SERVICE_REGISTRAR_PROVIDER = "io.smallrye.stork.serviceregistration.staticlist.StaticListServiceRegistrarProvider";
    private static final String CONSUL_SERVICE_REGISTRAR_TYPE = "consul";
    private static final String EUREKA_SERVICE_REGISTRAR_TYPE = "eureka";
    private static final String STATIC_SERVICE_REGISTRAR_TYPE = "static";
    private static final Logger LOGGER = Logger.getLogger(SmallRyeStorkProcessor.class.getName());

    @BuildStep
    void registerServiceProviders(BuildProducer<ServiceProviderBuildItem> services) {
        services.produce(new ServiceProviderBuildItem(io.smallrye.stork.spi.config.ConfigProvider.class.getName(),
                StorkConfigProvider.class.getName()));
        for (Class<?> providerClass : asList(LoadBalancerLoader.class, ServiceDiscoveryLoader.class,
                ServiceRegistrarLoader.class)) {
            services.produce(ServiceProviderBuildItem.allProvidersFromClassPath(providerClass.getName()));
        }
    }

    @BuildStep
    UnremovableBeanBuildItem unremoveableBeans() {
        return UnremovableBeanBuildItem.beanTypes(
                DotName.createSimple(ServiceDiscoveryProvider.class),
                DotName.createSimple(ServiceDiscoveryLoader.class),
                DotName.createSimple(LoadBalancerProvider.class),
                DotName.createSimple(LoadBalancerLoader.class),
                DotName.createSimple(ServiceRegistrarProvider.class),
                DotName.createSimple(ServiceRegistrarLoader.class));
    }

    @BuildStep
    AdditionalBeanBuildItem quarkusServiceDiscovery() {
        return AdditionalBeanBuildItem.unremovableOf(QuarkusServiceDiscoveryLoader.class);
    }

    /**
     * This build step is the fix for <a href="https://github.com/quarkusio/quarkus/issues/24444">#24444</a>.
     * Because Stork itself cannot depend on Quarkus, and we do not want to have extensions for all the service
     * discovery and load-balancer providers, we work around the issue by detecting when the kubernetes service
     * discovery is used and if the kubernetes extension is used.
     */
    @BuildStep
    @Produce(AlwaysBuildItem.class)
    void checkThatTheKubernetesExtensionIsUsedWhenKubernetesServiceDiscoveryInOnTheClasspath(Capabilities capabilities) {
        if (QuarkusClassLoader.isClassPresentAtRuntime(KUBERNETES_SERVICE_DISCOVERY_PROVIDER)) {
            if (!capabilities.isPresent(Capability.KUBERNETES_CLIENT)) {
                LOGGER.warn(
                        "The application is using the Stork Kubernetes Service Discovery provider but does not depend on the `quarkus-kubernetes-client` extension. "
                                +
                                "It is highly recommended to use the `io.quarkus:quarkus-kubernetes-client` extension with the Kubernetes service discovery. \n"
                                +
                                "To add this extension:" +
                                "\n - with the quarkus CLI, run: `quarkus ext add io.quarkus:quarkus-kubernetes-client`" +
                                "\n - with Apache Maven, run: `./mvnw quarkus:add-extension -Dextensions=\"io.quarkus:quarkus-kubernetes-client\"`"
                                +
                                "\n - or just add the `io.quarkus:quarkus-kubernetes-client` dependency to the project");
            }
        }
    }

    /**
     * This build step is the fix for <a href="https://github.com/quarkusio/quarkus/issues/54121">#54121</a>.
     * The Vert.x Consul client requires Jackson for JSON serialization. When a Consul Stork provider
     * (service discovery or service registration) is on the classpath without the {@code quarkus-jackson}
     * extension, the application fails at runtime with a cryptic {@code NoClassDefFoundError}.
     */
    @BuildStep
    @Produce(AlwaysBuildItem.class)
    void checkThatJacksonExtensionIsUsedWhenConsulIsOnTheClasspath(Capabilities capabilities) {
        if (isConsulPresentAtRuntime()) {
            if (!capabilities.isPresent(Capability.JACKSON)) {
                throw new ConfigurationException(
                        "The application is using a Stork Consul provider but does not depend on the `quarkus-jackson` extension."
                                + " The Vert.x Consul client requires Jackson for JSON serialization."
                                + " Without it, the application will fail at runtime with a NoClassDefFoundError."
                                + " Add the `io.quarkus:quarkus-jackson` extension to the project.");
            }
        }
    }

    /**
     * Initializes Stork and, if a supported Stork service registrar is present, configures the automatic service
     * registration and registers the service instances.
     * <p>
     * If a supported Stork service registrar is present (e.g., Consul or Eureka), this method
     * detects the registrar type and initializes its configuration, optionally including
     * health check information if Smallrye Health Check extension is present.
     * <p>
     * This step ensures a minimal and automatic setup experience for developers,
     * reducing manual configuration.
     */
    @BuildStep
    @Consume(AlwaysBuildItem.class)
    @Produce(StorkRegistrationConfigReadyBuildItem.class)
    @Produce(StorkInitializedBuildItem.class)
    ServiceStartBuildItem initializeStork(ServiceRegistrar serviceRegistrar, Capabilities capabilities) {
        String registrarType = getRegistrarType();
        boolean registrarPresent = registrarType != null;
        String healthCheckPath = registrarPresent ? getDefaultHealthCheckPath(capabilities, Config.get()) : "";
        serviceRegistrar
                .forService("io.quarkus.stork.initialize")
                .atPhase(Phase.DATA)
                .require(StorkConfiguration.class)
                .require(Vertx.class)
                .require(ArcContainer.class)
                // the ObservationCollector and the Stork providers can inject synthetic beans
                // initialized during the RUNTIME_INIT
                .afterBuildItem(SyntheticBeansRuntimeInitBuildItem.class)
                // the ShutdownEvent observers can still use Stork, so stop it after them
                .before("io.quarkus.arc.startup-event")
                .onStart((ctx, config, vertx, arcContainer) -> {
                    if (registrarPresent) {
                        StorkRegistrarConfigRecorder.setupServiceRegistrarConfig(config, registrarType, healthCheckPath);
                    }
                    SmallRyeStorkRecorder.initialize(config, vertx, arcContainer);
                    if (registrarPresent) {
                        SmallRyeStorkRegistrationRecorder.registerServiceInstance(config);
                    }
                    ctx.onStop(() -> {
                        if (registrarPresent) {
                            SmallRyeStorkRegistrationRecorder.deregisterServiceInstance(config);
                        }
                        Stork.shutdown();
                    });
                });
        return new ServiceStartBuildItem("smallrye-stork");
    }

    /**
     * Returns the type of the first supported Stork service registrar present at runtime.
     *
     * @return the registrar type, or {@code null} if no supported registrar is present
     */
    private static String getRegistrarType() {
        if (QuarkusClassLoader.isClassPresentAtRuntime(CONSUL_SERVICE_REGISTRAR_PROVIDER)) {
            return CONSUL_SERVICE_REGISTRAR_TYPE;
        } else if (QuarkusClassLoader.isClassPresentAtRuntime(EUREKA_SERVICE_REGISTRAR_PROVIDER)) {
            return EUREKA_SERVICE_REGISTRAR_TYPE;
        } else if (QuarkusClassLoader.isClassPresentAtRuntime(STATIC_SERVICE_REGISTRAR_PROVIDER)) {
            return STATIC_SERVICE_REGISTRAR_TYPE;
        }
        return null;
    }

    private static boolean isConsulPresentAtRuntime() {
        return QuarkusClassLoader.isClassPresentAtRuntime(CONSUL_SERVICE_DISCOVERY_PROVIDER)
                || QuarkusClassLoader.isClassPresentAtRuntime(CONSUL_SERVICE_REGISTRAR_PROVIDER);
    }

    private static String getDefaultHealthCheckPath(Capabilities capabilities, Config quarkusConfig) {
        String smallryeHealthCheckDefaultPath = "";
        if (capabilities.isPresent(Capability.SMALLRYE_HEALTH)) {
            smallryeHealthCheckDefaultPath = quarkusConfig.getConfigValue("quarkus.management.root-path").getValue() + "/"
                    + quarkusConfig.getConfigValue("quarkus.smallrye-health.root-path").getValue() + "/"
                    + quarkusConfig.getConfigValue("quarkus.smallrye-health.liveness-path").getValue();
            LOGGER.debugf("Using Smallrye Health Check defaults: %s", smallryeHealthCheckDefaultPath);
        }
        return smallryeHealthCheckDefaultPath;
    }

    private static final class AlwaysBuildItem extends EmptyBuildItem {
        // Just here to be sure we run the `checkThatTheKubernetesExtensionIsUsedWhenKubernetesServiceDiscoveryInOnTheClasspath` build step.
    }

}
