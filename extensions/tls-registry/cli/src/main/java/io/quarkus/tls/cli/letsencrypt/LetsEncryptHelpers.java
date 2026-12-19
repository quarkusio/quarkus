package io.quarkus.tls.cli.letsencrypt;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.cert.CertificateEncodingException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

import org.bouncycastle.util.io.pem.PemObject;
import org.bouncycastle.util.io.pem.PemReader;
import org.jboss.logging.Logger;
import org.wildfly.security.x500.cert.X509CertificateChainAndSigningKey;
import org.wildfly.security.x500.cert.acme.AcmeAccount;
import org.wildfly.security.x500.cert.acme.AcmeException;

import io.smallrye.certs.CertificateUtils;
import io.vertx.core.json.JsonObject;

public class LetsEncryptHelpers {

    public static final String DEFAULT_ACME_URL = "https://acme-v02.api.letsencrypt.org/directory";
    public static final String DEFAULT_ACME_STAGING_URL = "https://acme-staging-v02.api.letsencrypt.org/directory";
    public static final String TLS_AUDIT_LOG = "io.quarkus.tls.audit";

    static Logger LOGGER = Logger.getLogger(LetsEncryptHelpers.class);
    public static Logger AUDIT = Logger.getLogger(LetsEncryptHelpers.TLS_AUDIT_LOG);

    public static void writePrivateKeyAndCertificateChainsAsPem(PrivateKey pk, X509Certificate[] chain, File privateKeyFile,
            File certificateChainFile) throws Exception {
        if (pk == null) {
            throw new IllegalArgumentException("The private key cannot be null");
        }
        if (chain == null || chain.length == 0) {
            throw new IllegalArgumentException("The certificate chain cannot be null or empty");
        }

        AUDIT.debug("Writing private key to file: " + privateKeyFile.getAbsolutePath());
        CertificateUtils.writePrivateKeyToPem(pk, null, privateKeyFile);

        AUDIT.debug("Writing certificate chain to file: " + certificateChainFile.getAbsolutePath());

        if (chain.length == 1) {
            CertificateUtils.writeCertificateToPEM(chain[0], certificateChainFile);
            return;
        }

        // For some reason the method from CertificateUtils distinguishes the first certificate and the rest of the chain
        X509Certificate[] restOfTheChain = new X509Certificate[chain.length - 1];
        System.arraycopy(chain, 1, restOfTheChain, 0, chain.length - 1);
        CertificateUtils.writeCertificateToPEM(chain[0], certificateChainFile, restOfTheChain);
    }

    public static X509Certificate loadCertificateFromPEM(String pemFilePath) throws IOException, CertificateException {
        try (PemReader pemReader = new PemReader(new FileReader(pemFilePath))) {
            PemObject pemObject = pemReader.readPemObject();
            if (pemObject == null) {
                throw new IOException("Invalid PEM file: No PEM content found.");
            }
            byte[] content = pemObject.getContent();
            CertificateFactory certificateFactory = CertificateFactory.getInstance("X.509");
            return (X509Certificate) certificateFactory.generateCertificate(new ByteArrayInputStream(content));
        }
    }

    public static String createAccount(AcmeClient acmeClient,
            String letsEncryptPath,
            boolean staging,
            String contactEmail,
            String acmeServerUrl,
            String acmeStagingServerUrl) {
        LOGGER.infof("\uD83D\uDD35 Creating %s ACME account", (staging ? "staging" : "production"));

        // Use defaults if not specified
        String serverUrl = acmeServerUrl != null ? acmeServerUrl
                : DEFAULT_ACME_URL;
        String stagingServerUrl = acmeStagingServerUrl != null ? acmeStagingServerUrl
                : DEFAULT_ACME_STAGING_URL;

        // Warn about custom ACME servers (potential supply chain risk)
        if (acmeServerUrl != null && !acmeServerUrl.equals(DEFAULT_ACME_URL)) {
            AUDIT.warn("Using custom ACME server URL (not Let's Encrypt): " + acmeServerUrl);
        }
        if (acmeStagingServerUrl != null
                && !acmeStagingServerUrl.equals(DEFAULT_ACME_STAGING_URL)) {
            AUDIT.warn("Using custom ACME staging server URL: " + acmeStagingServerUrl);
        }

        AUDIT.info("Creating ACME account - email: " + contactEmail + ", staging: " + staging + ", server: "
                + (staging ? stagingServerUrl : serverUrl));

        AcmeAccount acmeAccount = AcmeAccount.builder()
                .setTermsOfServiceAgreed(true)
                .setServerUrl(serverUrl)
                .setStagingServerUrl(stagingServerUrl)
                .setContactUrls(new String[] { "mailto:" + contactEmail })
                .build();

        try {
            if (!acmeClient.createAccount(acmeAccount, staging)) {
                AUDIT.info("ACME account already exists - email: " + contactEmail + ", staging: " + staging);
                LOGGER.infof("\uD83D\uDD35 %s Let's Encrypt account %s already exists",
                        (staging ? "Staging" : "Production"),
                        contactEmail);
            } else {
                AUDIT.info("ACME account created successfully - email: " + contactEmail + ", staging: " + staging);
                LOGGER.infof("\uD83D\uDD35 %s Let's Encrypt account %s has been created",
                        (staging ? "Staging" : "Production"),
                        contactEmail);
            }
        } catch (AcmeException ex) {
            AUDIT.error("Failed to create ACME account - email: " + contactEmail + ", staging: " + staging, ex);
            LOGGER.error("⚠️ Failed to create Let's Encrypt account");
            throw new RuntimeException(ex);
        }

        JsonObject accountJson = convertAccountToJson(acmeAccount);
        saveAccount(letsEncryptPath, accountJson);
        return accountJson.encode();
    }

    private static JsonObject convertAccountToJson(AcmeAccount acmeAccount) {
        JsonObject json = new JsonObject();
        json.put("account-url", acmeAccount.getAccountUrl());
        json.put("contact-url", acmeAccount.getContactUrls()[0]);
        if (acmeAccount.getPrivateKey() != null) {
            json.put("private-key", new String(Base64.getEncoder().encode(acmeAccount.getPrivateKey().getEncoded()),
                    StandardCharsets.US_ASCII));
        }
        if (acmeAccount.getCertificate() != null) {
            try {
                json.put("certificate", new String(Base64.getEncoder().encode(acmeAccount.getCertificate().getEncoded()),
                        StandardCharsets.US_ASCII));
            } catch (CertificateEncodingException ex) {
                LOGGER.info("⚠\uFE0F Failed to get encoded certificate data");
                throw new RuntimeException(ex);
            }
        }
        if (acmeAccount.getKeyAlgorithmName() != null) {
            json.put("key-algorithm", acmeAccount.getKeyAlgorithmName());
        }
        json.put("key-size", acmeAccount.getKeySize());
        return json;
    }

    private static void saveAccount(String letsEncryptPath, JsonObject accountJson) {
        LOGGER.debugf("Saving account to %s", letsEncryptPath);

        // If more than one account must be supported, we can save accounts to unique files in .lets-encrypt/accounts
        // and require an account alias/id during operations requiring an account
        java.nio.file.Path accountPath = Paths.get(letsEncryptPath + "/account.json");
        try {
            AUDIT.debug("Writing ACME account to file: " + accountPath.toString());
            Files.copy(new ByteArrayInputStream(accountJson.encode().getBytes(StandardCharsets.US_ASCII)), accountPath,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            throw new RuntimeException("Failure to save the account", ex);
        }
    }

    public static void issueCertificate(
            AcmeClient acmeClient,
            File letsEncryptPath,
            boolean staging,
            String domain,
            File certChainPemLoc,
            File privateKeyPemLoc,
            String acmeServerUrl,
            String acmeStagingServerUrl,
            CertificateKeyAlgorithm keyAlgorithm) {
        AcmeAccount acmeAccount = getAccount(letsEncryptPath, acmeServerUrl, acmeStagingServerUrl);
        if (keyAlgorithm == null) {
            keyAlgorithm = CertificateKeyAlgorithm.DEFAULT;
        }

        AUDIT.info("Requesting certificate - domain: " + domain + ", staging: " + staging + ", server: "
                + (acmeServerUrl != null ? acmeServerUrl : "default") + ", key algorithm: " + keyAlgorithm);

        X509CertificateChainAndSigningKey certChainAndPrivateKey;
        try {
            certChainAndPrivateKey = acmeClient.obtainCertificateChain(acmeAccount, staging,
                    keyAlgorithm.keyAlgorithmName(), keyAlgorithm.keySize(), domain);
            AUDIT.info("Certificate chain obtained successfully - domain: " + domain + ", chain-length: "
                    + certChainAndPrivateKey.getCertificateChain().length);
        } catch (AcmeException t) {
            AUDIT.error("Failed to obtain certificate - domain: " + domain + ", staging: " + staging, t);
            throw new RuntimeException("Failed to obtain certificate: " + t.getMessage(), t);
        }
        LOGGER.info("\uD83D\uDD35 Certificate and private key issued, converting them to PEM files");

        AUDIT.info("Writing certificate to: " + certChainPemLoc.getAbsolutePath());
        AUDIT.info("Writing private key to: " + privateKeyPemLoc.getAbsolutePath());

        try {
            LetsEncryptHelpers.writePrivateKeyAndCertificateChainsAsPem(certChainAndPrivateKey.getSigningKey(),
                    certChainAndPrivateKey.getCertificateChain(), privateKeyPemLoc, certChainPemLoc);
        } catch (Exception ex) {
            AUDIT.error("Failed to write certificate files - cert: " + certChainPemLoc + ", key: "
                    + privateKeyPemLoc, ex);
            throw new RuntimeException("Failure to copy certificate pem: " + ex.getMessage(), ex);
        }
    }

    private static AcmeAccount getAccount(File letsEncryptPath, String acmeServerUrl, String acmeStagingServerUrl) {
        LOGGER.debugf("Getting account from %s", letsEncryptPath);

        // Use defaults if not specified
        String serverUrl = acmeServerUrl != null ? acmeServerUrl
                : DEFAULT_ACME_URL;
        String stagingServerUrl = acmeStagingServerUrl != null ? acmeStagingServerUrl
                : DEFAULT_ACME_STAGING_URL;

        JsonObject json = readAccountJson(letsEncryptPath);
        AcmeAccount.Builder builder = AcmeAccount.builder().setTermsOfServiceAgreed(true)
                .setServerUrl(serverUrl)
                .setStagingServerUrl(stagingServerUrl);

        String keyAlgorithm = json.getString("key-algorithm");
        builder.setKeyAlgorithmName(keyAlgorithm);
        builder.setKeySize(json.getInteger("key-size"));

        if (json.containsKey("private-key") && json.containsKey("certificate")) {
            PrivateKey privateKey = getPrivateKey(json.getString("private-key"), keyAlgorithm);
            X509Certificate certificate = getCertificate(json.getString("certificate"));

            builder.setKey(certificate, privateKey);
        }

        AcmeAccount acmeAccount = builder.build();

        acmeAccount.setContactUrls(new String[] { json.getString("contact-url") });
        acmeAccount.setAccountUrl(json.getString("account-url"));

        return acmeAccount;
    }

    private static JsonObject readAccountJson(File letsEncryptPath) {
        LOGGER.debugf("Reading account information from %s", letsEncryptPath);
        java.nio.file.Path accountPath = Paths.get(letsEncryptPath + "/account.json");
        try (FileInputStream fis = new FileInputStream(accountPath.toString())) {
            return new JsonObject(new String(fis.readAllBytes(), StandardCharsets.US_ASCII));
        } catch (IOException e) {
            throw new RuntimeException("Unable to read the account file, you must create account first");
        }
    }

    private static X509Certificate getCertificate(String encodedCert) {
        try {
            byte[] encodedBytes = Base64.getDecoder().decode(encodedCert);
            return (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(encodedBytes));
        } catch (Exception ex) {
            throw new RuntimeException("Failure to create a certificate", ex);
        }
    }

    private static PrivateKey getPrivateKey(String encodedKey, String keyAlgorithm) {
        try {
            KeyFactory f = KeyFactory.getInstance((keyAlgorithm == null || "RSA".equals(keyAlgorithm) ? "RSA" : "EC"));
            byte[] encodedBytes = Base64.getDecoder().decode(encodedKey);
            PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(encodedBytes);
            return f.generatePrivate(spec);
        } catch (Exception ex) {
            throw new RuntimeException("Failure to create a private key", ex);
        }
    }

    public static void renewCertificate(AcmeClient acmeClient,
            File letsEncryptPath,
            boolean staging,
            String domain,
            File certChainPemLoc,
            File privateKeyPemLoc,
            String acmeServerUrl,
            String acmeStagingServerUrl,
            CertificateKeyAlgorithm keyAlgorithm) {
        LOGGER.infof("\uD83D\uDD35 Renewing %s ACME certificate chain and private key",
                (staging ? "staging" : "production"));
        issueCertificate(acmeClient, letsEncryptPath, staging, domain, certChainPemLoc, privateKeyPemLoc,
                acmeServerUrl, acmeStagingServerUrl, keyAlgorithm);
    }

    public static void deactivateAccount(AcmeClient acmeClient, File letsEncryptPath, boolean staging,
            String acmeServerUrl, String acmeStagingServerUrl) throws IOException {
        AcmeAccount acmeAccount = getAccount(letsEncryptPath, acmeServerUrl, acmeStagingServerUrl);

        AUDIT.info("Deactivating ACME account - staging: " + staging + ", account-path: " + letsEncryptPath);
        LOGGER.infof("Deactivating %s ACME account", (staging ? "staging" : "production"));
        acmeClient.deactivateAccount(acmeAccount, staging);

        LOGGER.infof("Removing account file from %s", letsEncryptPath);

        java.nio.file.Path accountPath = Paths.get(letsEncryptPath + "/account.json");
        Files.deleteIfExists(accountPath);
        AUDIT.info("ACME account deactivated and account file deleted from: " + letsEncryptPath);
    }

    public static void adjustPermissions(File certFile, File keyFile) {
        // Certificate can be world-readable (public data)
        if (!certFile.setReadable(true, false)) {
            LOGGER.error("Failed to set certificate file readable");
        }
        if (!certFile.setWritable(true, true)) {
            LOGGER.error("Failed to set certificate file writable by owner only");
        }

        // Private key MUST be owner-only readable/writable (chmod 600)
        if (!keyFile.setReadable(false, false)) { // Remove group/world read
            LOGGER.warnf("Failed to set key file readable only by the owner: %s", keyFile.getAbsolutePath());
        }
        if (!keyFile.setWritable(false, false)) { // Remove group/world write
            LOGGER.warnf("Failed to set key file writable only by the owner : %s", keyFile.getAbsolutePath());
        }
        if (!keyFile.setExecutable(false, false)) { // Remove group/world execute
            LOGGER.warnf("Failed to set key file executable by owner only: %s", keyFile.getAbsolutePath());
        }

        // Then set owner-only permissions
        if (!keyFile.setReadable(true, true)) { // Owner-only read
            throw new SecurityException("Failed to set private key file readable by owner only. " +
                    "This is a critical security requirement to protect the private key.");
        }
        if (!keyFile.setWritable(true, true)) { // Owner-only write
            throw new SecurityException("Failed to set private key file writable by owner only. " +
                    "This is a critical security requirement to protect the private key.");
        }

        AUDIT.debug("Set secure permissions on private key file: " + keyFile.getAbsolutePath() + " (owner-only: rw-------)");
        LOGGER.debug("Set secure permissions on private key file (owner-only: rw-------)");
    }
}
