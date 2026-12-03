package io.quarkus.tls;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Map;

import javax.security.auth.x500.X500Principal;

import jakarta.inject.Inject;

import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import io.quarkus.runtime.QuarkusApplication;
import io.quarkus.runtime.annotations.QuarkusMain;
import io.quarkus.test.QuarkusProdModeTest;
import io.smallrye.certs.CertificateUtils;
import io.smallrye.certs.chain.CertificateChainGenerator;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerOptions;

public class SSLContextWithUntrustedWeakRootInChainPMT {

    @RegisterExtension
    static final QuarkusProdModeTest app = new QuarkusProdModeTest()
            .withApplicationRoot(jar -> jar.addClass(CompareClients.class))
            .setExpectExit(true);

    @Test
    void javaxNetSslAcceptsTheSameChainAsTheDefaultHttpClient(@TempDir File dir) throws Exception {
        generateCertificates(dir);
        // JSSE caches the default SSLContext. Set the trust store before the application JVM starts.
        app.setRuntimeProperties(Map.of(
                "javax.net.ssl.trustStore", new File(dir, "trust.p12").getAbsolutePath(),
                "javax.net.ssl.trustStorePassword", "changeit",
                "javax.net.ssl.trustStoreType", "PKCS12",
                "quarkus.tls.server.key-store.pem.0.cert", new File(dir, "chain.crt").getAbsolutePath(),
                "quarkus.tls.server.key-store.pem.0.key", new File(dir, "localhost.key").getAbsolutePath()));

        app.start();

        assertThat(app.getExitCode()).withFailMessage("%s", app.getStartupConsoleOutput()).isZero();
        assertThat(app.getStartupConsoleOutput()).contains(
                "JDK default: 200 OK, 4 peer certificates, last signed with MD5withRSA",
                "javax.net.ssl: 200 OK, 4 peer certificates, last signed with MD5withRSA");
    }

    @QuarkusMain
    public static class CompareClients implements QuarkusApplication {
        @Inject
        TlsConfigurationRegistry certificates;

        @Inject
        Vertx vertx;

        @Override
        public int run(String... args) throws Exception {
            HttpServer server = vertx.createHttpServer(new HttpServerOptions()
                    .setSsl(true)
                    .setKeyCertOptions(certificates.get("server").orElseThrow().getKeyStoreOptions()))
                    .requestHandler(rc -> rc.response().end("OK"))
                    .listen(0, "localhost").await();
            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create("https://localhost:" + server.actualPort()))
                        .timeout(Duration.ofSeconds(10)).build();
                send("JDK default", HttpClient.newHttpClient(), request);
                send("javax.net.ssl", HttpClient.newBuilder()
                        .sslContext(certificates.get("javax.net.ssl").orElseThrow().createSSLContext()).build(), request);
                return 0;
            } finally {
                server.close().await();
            }
        }

        private static void send(String name, HttpClient client, HttpRequest request) throws Exception {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            var chain = response.sslSession().orElseThrow().getPeerCertificates();
            var last = (X509Certificate) chain[chain.length - 1];
            System.out.printf("%s: %d %s, %d peer certificates, last signed with %s%n", name, response.statusCode(),
                    response.body(), chain.length, last.getSigAlgName());
        }
    }

    private static void generateCertificates(File dir) throws Exception {
        // root.crt, intermediate.crt, localhost.crt and localhost.key
        new CertificateChainGenerator(dir).generate();
        X509Certificate root = CertificateUtils.loadCertificate(new File(dir, "root.crt"));
        X509Certificate intermediate = CertificateUtils.loadCertificate(new File(dir, "intermediate.crt"));
        X509Certificate leaf = CertificateUtils.loadCertificate(new File(dir, "localhost.crt"));

        KeyStore trustStore = KeyStore.getInstance("PKCS12");
        trustStore.load(null, null);
        trustStore.setCertificateEntry("trusted-root", root);
        try (var out = Files.newOutputStream(dir.toPath().resolve("trust.p12"))) {
            trustStore.store(out, "changeit".toCharArray());
        }

        // The certificate generator neither cross-signs nor uses a weak signature algorithm
        KeyPairGenerator rsa = KeyPairGenerator.getInstance("RSA");
        rsa.initialize(2048);
        KeyPair legacyRootKeys = rsa.generateKeyPair();
        X500Principal legacyRootName = new X500Principal("CN=legacy-root");
        X509Certificate legacyRoot = caCertificate(BigInteger.ONE, legacyRootName, legacyRootKeys.getPublic(), legacyRootName,
                legacyRootKeys.getPrivate(), "MD5withRSA");
        // Same subject and key as the root trusted by the client, but issued by the legacy root
        X509Certificate crossSignedRoot = caCertificate(BigInteger.TWO, root.getSubjectX500Principal(), root.getPublicKey(),
                legacyRootName,
                legacyRootKeys.getPrivate(), "SHA256withRSA");

        CertificateUtils.writeCertificateToPEM(leaf, new File(dir, "chain.crt"), intermediate, crossSignedRoot, legacyRoot);
    }

    private static X509Certificate caCertificate(BigInteger serial, X500Principal subject, PublicKey subjectKey,
            X500Principal issuer,
            PrivateKey issuerKey, String signatureAlgorithm) throws Exception {
        Instant now = Instant.now();
        X509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(issuer, serial,
                Date.from(now.minus(Duration.ofDays(1))), Date.from(now.plus(Duration.ofDays(1))), subject, subjectKey);
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(true));
        return new JcaX509CertificateConverter()
                .getCertificate(builder.build(new JcaContentSignerBuilder(signatureAlgorithm).build(issuerKey)));
    }
}
