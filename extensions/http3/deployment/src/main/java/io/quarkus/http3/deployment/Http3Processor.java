package io.quarkus.http3.deployment;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter;
import org.jboss.logging.Logger;

import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.bootstrap.classloading.QuarkusClassLoader;
import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.LaunchModeBuildItem;
import io.quarkus.deployment.builditem.RunTimeConfigurationDefaultBuildItem;
import io.quarkus.deployment.builditem.ServiceStartBuildItem;
import io.quarkus.deployment.builditem.nativeimage.RuntimeInitializedClassBuildItem;
import io.quarkus.deployment.pkg.builditem.OutputTargetBuildItem;
import io.quarkus.http3.deployment.spi.Http3EnabledBuildItem;
import io.quarkus.http3.runtime.CertOrigin;
import io.quarkus.http3.runtime.Http3AltSvcHandler;
import io.quarkus.http3.runtime.Http3Customizer;
import io.quarkus.http3.runtime.Http3DevTlsSupplier;
import io.quarkus.http3.runtime.Http3Recorder;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.tls.deployment.spi.TlsCertificateBuildItem;
import io.quarkus.vertx.http.deployment.FilterBuildItem;
import io.quarkus.vertx.http.deployment.spi.HttpServerStartedBuildItem;
import io.smallrye.certs.CertificateGenerator;
import io.smallrye.certs.CertificateRequest;
import io.smallrye.certs.Format;
import io.smallrye.common.os.OS;
import io.smallrye.config.Config;

class Http3Processor {

    private static final Logger LOG = Logger.getLogger(Http3Processor.class);

    private static final String FEATURE = "http3";

    private static final String DEV_TLS_NAME = "http3-dev";
    private static final String DEV_TLS_PASSWORD = "http3-dev-password";

    private static final File DEV_CA_FILE = new File(System.getProperty("user.home"), ".quarkus/quarkus-dev-root-ca.pem");
    private static final File DEV_CA_KEY_FILE = new File(System.getProperty("user.home"),
            ".quarkus/quarkus-dev-root-key.pem");

    @BuildStep
    FeatureBuildItem feature() {
        return new FeatureBuildItem(FEATURE);
    }

    /*
     * When the http3 extension is present, the Vert.x QUIC substitutions do not activate
     * (IsQuarkusHttp3Absent returns false), so Quiche classes remain reachable.
     *
     * Their static initializers load native libraries or reference JNI-populated fields,
     * so they must be deferred to runtime.
     */
    @BuildStep
    void registerNettyQuicheRuntimeInitializedClasses(
            BuildProducer<RuntimeInitializedClassBuildItem> runtimeInitializedClasses) {
        runtimeInitializedClasses
                .produce(new RuntimeInitializedClassBuildItem("io.netty.handler.codec.quic.BoringSSL"));
        runtimeInitializedClasses
                .produce(new RuntimeInitializedClassBuildItem("io.netty.handler.codec.quic.BoringSSLAsyncPrivateKeyMethod"));
        runtimeInitializedClasses.produce(new RuntimeInitializedClassBuildItem(
                "io.netty.handler.codec.quic.BoringSSLNativeStaticallyReferencedJniMethods"));
        runtimeInitializedClasses
                .produce(new RuntimeInitializedClassBuildItem("io.netty.handler.codec.quic.BoringSSLPrivateKeyMethod"));
        runtimeInitializedClasses
                .produce(new RuntimeInitializedClassBuildItem("io.netty.handler.codec.quic.ConnectionIdChannelMap"));
        runtimeInitializedClasses
                .produce(new RuntimeInitializedClassBuildItem("io.netty.handler.codec.quic.InsecureQuicTokenHandler"));
        runtimeInitializedClasses
                .produce(new RuntimeInitializedClassBuildItem("io.netty.handler.codec.quic.Quic"));
        runtimeInitializedClasses
                .produce(new RuntimeInitializedClassBuildItem("io.netty.handler.codec.quic.Quiche"));
        runtimeInitializedClasses
                .produce(new RuntimeInitializedClassBuildItem("io.netty.handler.codec.quic.QuicConnectionAddress"));
        runtimeInitializedClasses
                .produce(new RuntimeInitializedClassBuildItem("io.netty.handler.codec.quic.QuicheError"));
        runtimeInitializedClasses
                .produce(new RuntimeInitializedClassBuildItem(
                        "io.netty.handler.codec.quic.QuicheNativeStaticallyReferencedJniMethods"));
        runtimeInitializedClasses
                .produce(new RuntimeInitializedClassBuildItem("io.netty.handler.codec.quic.QuicheQuicChannel"));
        runtimeInitializedClasses
                .produce(new RuntimeInitializedClassBuildItem("io.netty.handler.codec.quic.QuicheQuicCodec"));
        runtimeInitializedClasses
                .produce(new RuntimeInitializedClassBuildItem("io.netty.handler.codec.quic.QuicheQuicConnection"));
        runtimeInitializedClasses
                .produce(new RuntimeInitializedClassBuildItem("io.netty.handler.codec.quic.QuicheQuicServerCodec"));
        runtimeInitializedClasses
                .produce(new RuntimeInitializedClassBuildItem("io.netty.handler.codec.quic.QuicheQuicSslContext"));
        runtimeInitializedClasses
                .produce(new RuntimeInitializedClassBuildItem("io.netty.handler.codec.quic.QuicheQuicStreamChannel"));
        runtimeInitializedClasses
                .produce(new RuntimeInitializedClassBuildItem("io.netty.handler.codec.quic.QuicheSendInfo"));
        runtimeInitializedClasses.produce(
                new RuntimeInitializedClassBuildItem("io.netty.handler.codec.quic.SecureRandomQuicConnectionIdGenerator"));
        runtimeInitializedClasses
                .produce(new RuntimeInitializedClassBuildItem("io.netty.handler.codec.quic.SockaddrIn"));
        runtimeInitializedClasses
                .produce(new RuntimeInitializedClassBuildItem("io.netty.handler.codec.quic.QuicSslContextBuilder"));
    }

    @BuildStep
    Http3EnabledBuildItem enable(Http3BuildTimeConfig config) {
        if (!config.enabled()) {
            return null;
        }

        if (!isQuicNativeAvailable()) {
            throw new ConfigurationException(
                    "HTTP/3 is enabled but the native QUIC library is not on the classpath. " +
                            "Add a dependency on io.netty:netty-codec-native-quic with the classifier " +
                            "matching your platform (e.g. linux-x86_64, osx-aarch_64). " +
                            "Alternatively, set quarkus.http3.enabled=false to disable HTTP/3.");
        }

        LOG.info("HTTP/3 (QUIC) support enabled");
        return new Http3EnabledBuildItem();
    }

    @BuildStep
    AdditionalBeanBuildItem registerCustomizer(Http3BuildTimeConfig config) {
        if (!config.enabled()) {
            return null;
        }
        return AdditionalBeanBuildItem.unremovableOf(Http3Customizer.class);
    }

    @BuildStep
    FilterBuildItem altSvcFilter(Http3BuildTimeConfig config, Http3EnabledBuildItem http3Enabled) {
        if (!config.enabled() || !config.altSvc()) {
            return null;
        }
        return new FilterBuildItem(new Http3AltSvcHandler(), 10);
    }

    @BuildStep
    Http3CertOriginBuildItem autoConfigureTls(
            Http3EnabledBuildItem http3Enabled,
            LaunchModeBuildItem launchMode,
            OutputTargetBuildItem outputTarget,
            BuildProducer<TlsCertificateBuildItem> tlsCertificateProducer,
            BuildProducer<RunTimeConfigurationDefaultBuildItem> runtimeConfigDefaultProducer) {

        if (isTlsAlreadyConfigured()) {
            return new Http3CertOriginBuildItem(CertOrigin.CONFIGURED);
        }

        if (launchMode.getLaunchMode() == LaunchMode.NORMAL) {
            LOG.warn("HTTP/3 is enabled but no TLS configuration was detected at build time. "
                    + "HTTP/3 requires TLS. If TLS is not configured at runtime, the server will fail to start. "
                    + "Configure quarkus.tls.key-store.* or set quarkus.http3.enabled=false to disable HTTP/3.");
            return new Http3CertOriginBuildItem(CertOrigin.CONFIGURED);
        }

        // Dev or test mode: auto-generate a certificate
        CertOrigin certOrigin;
        Path outputDir = outputTarget.getOutputDirectory().resolve("http3-dev-cert");
        try {
            Files.createDirectories(outputDir);

            CertificateRequest request = new CertificateRequest()
                    .withName(DEV_TLS_NAME)
                    .withCN("localhost")
                    .withPassword(DEV_TLS_PASSWORD)
                    .withDuration(Duration.ofDays(365))
                    .withFormat(Format.PKCS12);

            if (DEV_CA_FILE.exists() && DEV_CA_KEY_FILE.exists()) {
                X509Certificate caCert = loadDevCaCertificate();
                PrivateKey caKey = loadDevCaPrivateKey();
                request.signedWith(caCert, caKey);
                LOG.info("HTTP/3: auto-generated TLS certificate signed by Quarkus Dev CA");
                certOrigin = CertOrigin.DEV_CA;
            } else {
                LOG.info("HTTP/3: auto-generated self-signed TLS certificate "
                        + "(run 'quarkus tls generate-quarkus-ca --install' for browser-trusted certificates)");
                certOrigin = CertOrigin.SELF_SIGNED;
            }

            new CertificateGenerator(outputDir, true).generate(request);
        } catch (Exception e) {
            throw new RuntimeException("Failed to auto-generate TLS certificate for HTTP/3 dev mode", e);
        }

        String keystorePath = outputDir.resolve(DEV_TLS_NAME + "-keystore.p12").toAbsolutePath().toString();
        tlsCertificateProducer.produce(
                new TlsCertificateBuildItem(DEV_TLS_NAME, new Http3DevTlsSupplier(keystorePath, DEV_TLS_PASSWORD)));
        runtimeConfigDefaultProducer.produce(
                new RunTimeConfigurationDefaultBuildItem("quarkus.http.tls-configuration-name", DEV_TLS_NAME));
        runtimeConfigDefaultProducer.produce(
                new RunTimeConfigurationDefaultBuildItem("quarkus.http.insecure-requests", "redirect"));
        LOG.info("HTTP/3: insecure HTTP requests will be redirected to HTTPS "
                + "(set quarkus.http.insecure-requests=enabled to allow plain HTTP)");
        return new Http3CertOriginBuildItem(certOrigin);
    }

    @BuildStep
    void setCertOrigin(
            Http3EnabledBuildItem http3Enabled,
            Http3CertOriginBuildItem certOriginItem,
            ServiceRegistrar serviceRegistrar) {
        CertOrigin certOrigin = certOriginItem.getCertOrigin();
        serviceRegistrar
                .forService("io.quarkus.http3.cert-origin")
                .atPhase(Phase.STATIC_INIT)
                .onStart(ctx -> Http3Recorder.setCertOrigin(certOrigin));
    }

    @BuildStep
    void verifyTlsInProductionMode(
            Http3EnabledBuildItem http3Enabled, // Only produced if configured.
            LaunchModeBuildItem launchMode,
            ServiceRegistrar serviceRegistrar) {
        if (launchMode.getLaunchMode() == LaunchMode.NORMAL) {
            serviceRegistrar
                    .forService("io.quarkus.http3.verify-tls")
                    .atPhase(Phase.APPLICATION)
                    .afterBuildItem(HttpServerStartedBuildItem.class)
                    .afterBuildItem(ServiceStartBuildItem.class)
                    .onStart(ctx -> Http3Recorder.checkTls());
        }
    }

    private static boolean isTlsAlreadyConfigured() {
        Config config = Config.get();

        Optional<String> tlsConfigName = config.getOptionalValue("quarkus.http.tls-configuration-name", String.class);
        if (tlsConfigName.isPresent()) {
            return true;
        }

        List<String> tlsKeyStoreProperties = List.of(
                "quarkus.tls.key-store.p12.path",
                "quarkus.tls.key-store.jks.path",
                "quarkus.tls.key-store.pem.keys");
        for (String prop : tlsKeyStoreProperties) {
            if (config.getOptionalValue(prop, String.class).isPresent()) {
                return true;
            }
        }

        List<String> legacySslProperties = List.of(
                "quarkus.http.ssl.certificate.key-store-file",
                "quarkus.http.ssl.certificate.files",
                "quarkus.http.ssl.certificate.key-files");
        for (String prop : legacySslProperties) {
            if (config.getOptionalValue(prop, String.class).isPresent()) {
                return true;
            }
        }

        return false;
    }

    private static X509Certificate loadDevCaCertificate() throws Exception {
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        try (FileInputStream fis = new FileInputStream(DEV_CA_FILE)) {
            return (X509Certificate) cf.generateCertificate(fis);
        }
    }

    private static PrivateKey loadDevCaPrivateKey() throws Exception {
        try (BufferedReader reader = new BufferedReader(new FileReader(DEV_CA_KEY_FILE));
                PEMParser pemParser = new PEMParser(reader)) {
            Object obj = pemParser.readObject();
            if (obj instanceof KeyPair kp) {
                return kp.getPrivate();
            } else if (obj instanceof PrivateKeyInfo pki) {
                return new JcaPEMKeyConverter().getPrivateKey(pki);
            } else {
                throw new IllegalStateException(
                        "The file " + DEV_CA_KEY_FILE.getAbsolutePath()
                                + " does not contain a valid private key: " + obj.getClass().getName());
            }
        }
    }

    private record QuicNativeLibrary(OS os, String arch, String name) {
        boolean isPresent() {
            return QuarkusClassLoader.isResourcePresentAtRuntime("META-INF/native/" + name);
        }

        String getOsAndArch() {
            String o = os == OS.MAC ? "osx" : os.name().toLowerCase();
            return o + "-" + arch;
        }
    }

    private static final List<QuicNativeLibrary> QUIC_LIBS = List.of(
            new QuicNativeLibrary(OS.LINUX, "aarch_64", "libnetty_quiche42_linux_aarch_64.so"),
            new QuicNativeLibrary(OS.LINUX, "x86_64", "libnetty_quiche42_linux_x86_64.so"),
            new QuicNativeLibrary(OS.MAC, "aarch_64", "libnetty_quiche42_osx_aarch_64.jnilib"),
            new QuicNativeLibrary(OS.MAC, "x86_64", "libnetty_quiche42_osx_x86_64.jnilib"),
            new QuicNativeLibrary(OS.WINDOWS, "x86_64", "netty_quiche42_windows_x86_64.dll"));

    /**
     * Verifies the Quic native libraries present on the runtime classpath, and print in the log the available variants.
     *
     * @return whether at least on native library is available.
     */
    private static boolean isQuicNativeAvailable() {
        var found = QUIC_LIBS.stream().filter(QuicNativeLibrary::isPresent).toList();
        if (found.isEmpty()) {
            return false;
        } else {
            String list = found.stream().map(QuicNativeLibrary::getOsAndArch).collect(Collectors.joining(", "));
            LOG.infof("Found Quic (native) libraries for the following OS/Architecture: %s", list);
            return true;
        }
    }

}
