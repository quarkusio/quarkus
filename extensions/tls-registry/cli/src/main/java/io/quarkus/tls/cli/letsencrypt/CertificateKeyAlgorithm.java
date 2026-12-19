package io.quarkus.tls.cli.letsencrypt;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.security.PublicKey;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * The algorithm of the key pair generated for a Let's Encrypt certificate, as set with the {@code --key-algorithm} option.
 * <p>
 * Each value names a complete key algorithm, such as {@code RSA-3072} or {@code EC-384}, so new algorithms, for example
 * ML-DSA, can be added later without new command options.
 */
public enum CertificateKeyAlgorithm {

    RSA_2048("RSA-2048", "RSA", 2048),
    RSA_3072("RSA-3072", "RSA", 3072),
    RSA_4096("RSA-4096", "RSA", 4096),
    /**
     * ECDSA key on the P-256 curve.
     */
    EC_256("EC-256", "EC", 256),
    /**
     * ECDSA key on the P-384 curve.
     */
    EC_384("EC-384", "EC", 384);

    public static final CertificateKeyAlgorithm DEFAULT = RSA_2048;

    private final String value;
    private final String keyAlgorithmName;
    private final int keySize;

    CertificateKeyAlgorithm(String value, String keyAlgorithmName, int keySize) {
        this.value = value;
        this.keyAlgorithmName = keyAlgorithmName;
        this.keySize = keySize;
    }

    /**
     * @return the value used on the command line, for example {@code EC-384}
     */
    public String value() {
        return value;
    }

    /**
     * @return the key pair algorithm name passed to the ACME client, {@code RSA} or {@code EC}
     */
    public String keyAlgorithmName() {
        return keyAlgorithmName;
    }

    /**
     * @return the key size passed to the ACME client, for EC keys it selects the curve
     */
    public int keySize() {
        return keySize;
    }

    /**
     * Works out the key algorithm to request.
     *
     * @param value the value of the {@code --key-algorithm} option, may be {@code null}
     * @param currentCertificate the current certificate, used when {@code value} is {@code null}, may be {@code null}
     * @return the requested key algorithm, else the key algorithm of the current certificate, else the default one
     * @throws IllegalArgumentException if the value is not supported
     */
    public static CertificateKeyAlgorithm resolve(String value, File currentCertificate) {
        if (value != null) {
            return fromValue(value);
        }
        CertificateKeyAlgorithm current = fromCertificateFile(currentCertificate);
        return current != null ? current : DEFAULT;
    }

    /**
     * @param value the value of the {@code --key-algorithm} option, the case is ignored
     * @return the key algorithm
     * @throws IllegalArgumentException if the value is not supported
     */
    public static CertificateKeyAlgorithm fromValue(String value) {
        if (value != null) {
            String trimmed = value.trim();
            for (CertificateKeyAlgorithm keyAlgorithm : values()) {
                if (keyAlgorithm.value.equalsIgnoreCase(trimmed)) {
                    return keyAlgorithm;
                }
            }
        }
        throw new IllegalArgumentException(
                "Unsupported key algorithm '" + value + "', supported values are " + supportedValues());
    }

    /**
     * Reads the key algorithm of the first certificate found in the given PEM file.
     *
     * @param certificateFile the certificate file, may be {@code null}
     * @return the key algorithm, or {@code null} if the file cannot be read or its key algorithm is not supported
     */
    static CertificateKeyAlgorithm fromCertificateFile(File certificateFile) {
        if (certificateFile == null || !certificateFile.isFile()) {
            return null;
        }
        try (InputStream is = new FileInputStream(certificateFile)) {
            X509Certificate certificate = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(is);
            return fromPublicKey(certificate.getPublicKey());
        } catch (Exception e) {
            LetsEncryptHelpers.LOGGER.debugf(e, "Unable to read the key algorithm of %s", certificateFile);
            return null;
        }
    }

    private static CertificateKeyAlgorithm fromPublicKey(PublicKey publicKey) {
        String algorithm;
        int keySize;
        if (publicKey instanceof RSAPublicKey rsa) {
            algorithm = "RSA";
            keySize = rsa.getModulus().bitLength();
        } else if (publicKey instanceof ECPublicKey ec) {
            algorithm = "EC";
            keySize = ec.getParams().getCurve().getField().getFieldSize();
        } else {
            algorithm = publicKey.getAlgorithm();
            keySize = -1;
        }
        for (CertificateKeyAlgorithm keyAlgorithm : values()) {
            if (keyAlgorithm.keyAlgorithmName.equals(algorithm) && keyAlgorithm.keySize == keySize) {
                return keyAlgorithm;
            }
        }
        LetsEncryptHelpers.LOGGER.warnf("The key of the current certificate (%s%s) is not a supported key algorithm, "
                + "the new certificate uses %s. Set --key-algorithm to choose another key algorithm",
                algorithm, keySize > 0 ? " " + keySize : "", DEFAULT);
        return null;
    }

    static String supportedValues() {
        return Arrays.stream(values()).map(CertificateKeyAlgorithm::value).collect(Collectors.joining(", "));
    }

    @Override
    public String toString() {
        return value;
    }
}
