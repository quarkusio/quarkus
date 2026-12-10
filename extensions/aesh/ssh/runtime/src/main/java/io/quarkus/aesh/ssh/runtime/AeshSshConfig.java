package io.quarkus.aesh.ssh.runtime;

import java.time.Duration;
import java.util.Optional;

import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * Configuration for the Aesh SSH terminal extension.
 */
@ConfigRoot(phase = ConfigPhase.RUN_TIME)
@ConfigMapping(prefix = "quarkus.aesh.ssh")
public interface AeshSshConfig {

    /**
     * SSH server port.
     */
    @WithDefault("2222")
    int port();

    /**
     * SSH server bind address.
     */
    @WithDefault("localhost")
    String host();

    /**
     * Path to the host key file.
     * If the file does not exist, a new RSA key pair will be generated and saved to this path.
     */
    @WithDefault("hostkey.ser")
    String hostKeyFile();

    /**
     * Password for SSH authentication.
     * <p>
     * When set together with {@code authorized-keys-file}, clients can authenticate
     * with either method. When only {@code authorized-keys-file} is set, password
     * authentication is rejected. When neither is set, any password is accepted in
     * development and test mode (with a startup warning); in production the SSH
     * terminal refuses to start.
     * <p>
     * Avoid storing the password in plaintext in {@code application.properties}.
     * Instead, reference an environment variable:
     *
     * <pre>
     * quarkus.aesh.ssh.password=${SSH_PASSWORD}
     * </pre>
     */
    Optional<String> password();

    /**
     * Path to an OpenSSH-format authorized_keys file for public key authentication.
     * This is the recommended authentication method for production environments.
     * When set, clients can authenticate with a private key whose public key
     * is listed in this file — and password authentication is rejected unless
     * {@code password} is also configured. Can be used alongside password
     * authentication.
     */
    Optional<String> authorizedKeysFile();

    /**
     * Maximum number of concurrent SSH sessions.
     * Zero means no limit.
     */
    @WithDefault("0")
    int maxConnections();

    /**
     * Idle timeout for SSH sessions. If a session has no input activity
     * for this duration, it will be closed. If not set, sessions can
     * remain idle indefinitely.
     */
    Optional<Duration> idleTimeout();
}
