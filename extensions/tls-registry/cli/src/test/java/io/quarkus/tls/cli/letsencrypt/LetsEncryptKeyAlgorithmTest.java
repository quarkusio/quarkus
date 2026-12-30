package io.quarkus.tls.cli.letsencrypt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;

import javax.security.auth.x500.X500Principal;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.wildfly.security.x500.cert.SelfSignedX509CertificateAndSigningKey;
import org.wildfly.security.x500.cert.X509CertificateChainAndSigningKey;
import org.wildfly.security.x500.cert.acme.AcmeAccount;

import io.vertx.core.json.JsonObject;
import picocli.CommandLine;

class LetsEncryptKeyAlgorithmTest {

    @TempDir
    Path dir;

    private File letsEncryptDir;
    private File certFile;
    private File keyFile;
    private RecordingAcmeClient client;

    @BeforeEach
    void setUp() throws Exception {
        letsEncryptDir = dir.resolve(".letsencrypt").toFile();
        letsEncryptDir.mkdirs();
        certFile = new File(letsEncryptDir, "lets-encrypt.crt");
        keyFile = new File(letsEncryptDir, "lets-encrypt.key");

        // The account key is not the certificate key, keep it RSA to check that it is not used
        JsonObject account = new JsonObject()
                .put("key-algorithm", "RSA")
                .put("key-size", 2048)
                .put("contact-url", "mailto:admin@example.com")
                .put("account-url", "https://acme.example.com/acct/1");
        Files.writeString(new File(letsEncryptDir, "account.json").toPath(), account.encode(),
                StandardCharsets.US_ASCII);

        client = new RecordingAcmeClient();
    }

    @AfterEach
    void tearDown() {
        client.close();
    }

    @Test
    void testIssueUsesDefaultKeyAlgorithm() {
        LetsEncryptHelpers.issueCertificate(client, letsEncryptDir, true, "example.com", certFile, keyFile, null, null,
                CertificateKeyAlgorithm.resolve(null, null));

        assertEquals(List.of("RSA 2048"), client.requests);
        assertEquals(CertificateKeyAlgorithm.RSA_2048, CertificateKeyAlgorithm.fromCertificateFile(certFile));
    }

    @Test
    void testIssueUsesRequestedKeyAlgorithm() {
        LetsEncryptHelpers.issueCertificate(client, letsEncryptDir, true, "example.com", certFile, keyFile, null, null,
                CertificateKeyAlgorithm.resolve("EC-384", null));

        assertEquals(List.of("EC 384"), client.requests);
        assertEquals(CertificateKeyAlgorithm.EC_384, CertificateKeyAlgorithm.fromCertificateFile(certFile));
    }

    @Test
    void testRenewKeepsKeyAlgorithmOfCurrentCertificate() {
        LetsEncryptHelpers.issueCertificate(client, letsEncryptDir, true, "example.com", certFile, keyFile, null, null,
                CertificateKeyAlgorithm.resolve("EC-384", null));

        // Renew without --key-algorithm, as the renew command does
        LetsEncryptHelpers.renewCertificate(client, letsEncryptDir, true, "example.com", certFile, keyFile, null, null,
                CertificateKeyAlgorithm.resolve(null, certFile));

        assertEquals(List.of("EC 384", "EC 384"), client.requests);
        assertEquals(CertificateKeyAlgorithm.EC_384, CertificateKeyAlgorithm.fromCertificateFile(certFile));
    }

    @Test
    void testRenewCanChangeKeyAlgorithm() {
        LetsEncryptHelpers.issueCertificate(client, letsEncryptDir, true, "example.com", certFile, keyFile, null, null,
                CertificateKeyAlgorithm.resolve("EC-384", null));

        LetsEncryptHelpers.renewCertificate(client, letsEncryptDir, true, "example.com", certFile, keyFile, null, null,
                CertificateKeyAlgorithm.resolve("RSA-3072", certFile));

        assertEquals(List.of("EC 384", "RSA 3072"), client.requests);
        assertEquals(CertificateKeyAlgorithm.RSA_3072, CertificateKeyAlgorithm.fromCertificateFile(certFile));
    }

    @Test
    void testCommandOptions() {
        LetsEncryptIssueCommand issue = new LetsEncryptIssueCommand();
        new CommandLine(issue).parseArgs("-d", "example.com", "--management-url", "http://localhost:9000",
                "--email", "admin@example.com", "--key-algorithm", "EC-384");
        assertEquals("EC-384", issue.keyAlgorithm);

        LetsEncryptRenewCommand renew = new LetsEncryptRenewCommand();
        new CommandLine(renew).parseArgs("-d", "example.com", "--management-url", "http://localhost:9000");
        assertNull(renew.keyAlgorithm);

        new CommandLine(renew).parseArgs("-d", "example.com", "--management-url", "http://localhost:9000",
                "--key-algorithm", "rsa-4096");
        assertEquals("rsa-4096", renew.keyAlgorithm);
    }

    /**
     * Records the key algorithm requested for each certificate and returns a certificate with a key of that algorithm,
     * without talking to an ACME server.
     */
    static class RecordingAcmeClient extends AcmeClient {

        final List<String> requests = new ArrayList<>();

        RecordingAcmeClient() {
            super("http://localhost:9000", null, null, null, false);
        }

        @Override
        public X509CertificateChainAndSigningKey obtainCertificateChain(AcmeAccount account, boolean staging,
                String keyAlgorithmName, int keySize, String... domainNames) {
            requests.add(keyAlgorithmName + " " + keySize);
            SelfSignedX509CertificateAndSigningKey generated = SelfSignedX509CertificateAndSigningKey.builder()
                    .setDn(new X500Principal("CN=" + domainNames[0]))
                    .setKeyAlgorithmName(keyAlgorithmName)
                    .setKeySize(keySize)
                    .build();
            return new X509CertificateChainAndSigningKey(
                    new X509Certificate[] { generated.getSelfSignedCertificate() },
                    generated.getSigningKey());
        }
    }
}
