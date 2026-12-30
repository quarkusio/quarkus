package io.quarkus.tls.cli.letsencrypt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.security.auth.x500.X500Principal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.wildfly.security.x500.cert.SelfSignedX509CertificateAndSigningKey;

import io.smallrye.certs.CertificateUtils;

class CertificateKeyAlgorithmTest {

    @TempDir
    Path dir;

    @Test
    void testDefault() {
        assertEquals(CertificateKeyAlgorithm.RSA_2048, CertificateKeyAlgorithm.DEFAULT);
        assertEquals(CertificateKeyAlgorithm.RSA_2048, CertificateKeyAlgorithm.resolve(null, null));
    }

    @Test
    void testValues() {
        assertEquals(CertificateKeyAlgorithm.RSA_2048, CertificateKeyAlgorithm.resolve("RSA-2048", null));
        assertEquals(CertificateKeyAlgorithm.RSA_3072, CertificateKeyAlgorithm.resolve("rsa-3072", null));
        assertEquals(CertificateKeyAlgorithm.RSA_4096, CertificateKeyAlgorithm.resolve(" RSA-4096 ", null));
        assertEquals(CertificateKeyAlgorithm.EC_256, CertificateKeyAlgorithm.resolve("EC-256", null));
        assertEquals(CertificateKeyAlgorithm.EC_384, CertificateKeyAlgorithm.resolve("ec-384", null));

        assertEquals("EC", CertificateKeyAlgorithm.EC_384.keyAlgorithmName());
        assertEquals(384, CertificateKeyAlgorithm.EC_384.keySize());
    }

    @Test
    void testUnsupportedValues() {
        for (String value : new String[] { "", "RSA", "EC", "RSA-1024", "RSA-8192", "EC-521", "ML-DSA-65" }) {
            assertThrows(IllegalArgumentException.class, () -> CertificateKeyAlgorithm.resolve(value, null), value);
        }
    }

    @Test
    void testRenewalKeepsKeyAlgorithmOfCurrentCertificate() throws Exception {
        File rsa = writeCertificate("RSA", 3072);
        assertEquals(CertificateKeyAlgorithm.RSA_3072, CertificateKeyAlgorithm.resolve(null, rsa));

        File p256 = writeCertificate("EC", 256);
        assertEquals(CertificateKeyAlgorithm.EC_256, CertificateKeyAlgorithm.resolve(null, p256));

        File p384 = writeCertificate("EC", 384);
        assertEquals(CertificateKeyAlgorithm.EC_384, CertificateKeyAlgorithm.resolve(null, p384));
        // The option wins over the current certificate
        assertEquals(CertificateKeyAlgorithm.RSA_3072, CertificateKeyAlgorithm.resolve("RSA-3072", p384));
    }

    @Test
    void testRenewalWithUnknownCurrentKeyAlgorithm() throws Exception {
        File p521 = writeCertificate("EC", 521);
        assertNull(CertificateKeyAlgorithm.fromCertificateFile(p521));
        assertEquals(CertificateKeyAlgorithm.DEFAULT, CertificateKeyAlgorithm.resolve(null, p521));

        assertEquals(CertificateKeyAlgorithm.DEFAULT,
                CertificateKeyAlgorithm.resolve(null, dir.resolve("missing.crt").toFile()));

        Path invalid = dir.resolve("invalid.crt");
        Files.writeString(invalid, "not a certificate", StandardCharsets.US_ASCII);
        assertEquals(CertificateKeyAlgorithm.DEFAULT, CertificateKeyAlgorithm.resolve(null, invalid.toFile()));
    }

    private File writeCertificate(String algorithm, int keySize) throws Exception {
        SelfSignedX509CertificateAndSigningKey generated = SelfSignedX509CertificateAndSigningKey.builder()
                .setDn(new X500Principal("CN=localhost"))
                .setKeyAlgorithmName(algorithm)
                .setKeySize(keySize)
                .build();
        File file = dir.resolve(algorithm + "-" + keySize + ".crt").toFile();
        CertificateUtils.writeCertificateToPEM(generated.getSelfSignedCertificate(), file);
        return file;
    }
}
