package io.quarkus.aesh.ssh.deployment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

import org.apache.sshd.common.config.keys.PublicKeyEntry;

/**
 * Shares one RSA key pair and authorized_keys file between the two loads of a
 * test class.
 * <p>
 * {@code QuarkusExtensionTest} loads the test class twice: once in the JUnit
 * classloader (which registers the {@code @RegisterExtension} config, including
 * the authorized-keys-file path) and once in the Quarkus classloader (whose
 * static initializer runs again and whose instances execute the test methods).
 * A key pair generated in a plain static block therefore differs between the
 * two loads — the server authorizes the first pair while the test signs with
 * the second, so key-based tests silently pass only via a configured password.
 * <p>
 * The first load generates the pair and stores its encodings plus the
 * authorized_keys path in a system property (global to the JVM, so visible
 * from both classloaders); the second load restores the same pair and path.
 */
final class SshTestKeys {

    private SshTestKeys() {
    }

    record Material(KeyPair keyPair, Path authorizedKeysFile) {
    }

    /**
     * Returns the shared key material for the given property key, generating
     * and publishing it on first use.
     *
     * @param property the system property under which the material is shared
     */
    static Material get(String property) {
        String stored = System.getProperty(property);
        if (stored != null) {
            return restore(stored);
        }
        return generate(property);
    }

    private static Material restore(String stored) {
        try {
            // Split into at most three parts: the authorized_keys file path
            // may itself contain spaces.
            String[] parts = stored.split(" ", 3);
            KeyFactory factory = KeyFactory.getInstance("RSA");
            PrivateKey privateKey = factory.generatePrivate(
                    new PKCS8EncodedKeySpec(Base64.getDecoder().decode(parts[0])));
            PublicKey publicKey = factory.generatePublic(
                    new X509EncodedKeySpec(Base64.getDecoder().decode(parts[1])));
            return new Material(new KeyPair(publicKey, privateKey), Path.of(parts[2]));
        } catch (GeneralSecurityException e) {
            throw new RuntimeException("Failed to restore shared SSH test key pair", e);
        }
    }

    private static Material generate(String property) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair keyPair = generator.generateKeyPair();

            Path authorizedKeysFile = Files.createTempFile(
                    "authorized_keys_" + property.replaceAll("[^A-Za-z0-9]", "_"), "");
            Files.writeString(authorizedKeysFile,
                    PublicKeyEntry.toString(keyPair.getPublic()) + System.lineSeparator());
            // Best-effort cleanup: the server reads this file during startup,
            // so delete it on JVM exit rather than from a test lifecycle
            // callback.
            authorizedKeysFile.toFile().deleteOnExit();

            // The property stays for the lifetime of the JVM: it is the
            // sharing channel between the two classloader loads, and its
            // name is unique per test class.
            System.setProperty(property,
                    Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded()) + " "
                            + Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded()) + " "
                            + authorizedKeysFile);
            return new Material(keyPair, authorizedKeysFile);
        } catch (NoSuchAlgorithmException | IOException e) {
            throw new RuntimeException("Failed to set up shared SSH test key pair", e);
        }
    }
}
