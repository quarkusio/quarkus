package io.quarkus.aesh.ssh.deployment;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;

import org.aesh.command.Command;
import org.aesh.command.CommandDefinition;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;
import org.apache.sshd.client.SshClient;
import org.apache.sshd.client.config.keys.ClientIdentityLoader;
import org.apache.sshd.client.keyverifier.AcceptAllServerKeyVerifier;
import org.apache.sshd.client.session.ClientSession;
import org.apache.sshd.common.NamedResource;
import org.apache.sshd.common.config.keys.FilePasswordProvider;
import org.apache.sshd.common.session.SessionContext;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * Tests that both password and public key authentication work together when
 * both are configured on the SSH server.
 * <p>
 * The key pair is shared across the JUnit and Quarkus classloader loads (see
 * {@link SshTestKeys}), and the key-based tests send no password fallback, so
 * they prove the key path rather than passing via the configured password.
 */
public class AeshSshCombinedAuthTest {

    private static final int SSH_PORT = 12232;
    private static final String SERVER_PASSWORD = "combined-test-password";
    // One material instance shared across the JUnit and Quarkus classloader
    // loads; the authorized_keys file from the same shared material is what
    // the server is configured with below.
    private static final SshTestKeys.Material KEYS = SshTestKeys
            .get(AeshSshCombinedAuthTest.class.getName() + ".keys");
    private static final KeyPair TEST_KEY_PAIR = KEYS.keyPair();
    private static final KeyPair WRONG_KEY_PAIR;

    static {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            WRONG_KEY_PAIR = generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("Failed to set up test keys", e);
        }
    }

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(
                    HelloCommand.class,
                    GoodbyeCommand.class,
                    // See AeshSshPublicKeyAuthTest: the application root must
                    // carry SshTestKeys for the Quarkus-classloader load.
                    SshTestKeys.class))
            .overrideConfigKey("quarkus.aesh.ssh.port", String.valueOf(SSH_PORT))
            .overrideConfigKey("quarkus.aesh.ssh.password", SERVER_PASSWORD)
            .overrideConfigKey("quarkus.aesh.ssh.authorized-keys-file", KEYS.authorizedKeysFile().toString());

    private static SshClient createClient() {
        SshClient client = SshClient.setUpDefaultClient();
        client.setServerKeyVerifier(AcceptAllServerKeyVerifier.INSTANCE);
        client.setClientIdentityLoader(new ClientIdentityLoader() {
            @Override
            public boolean isValidLocation(NamedResource location) {
                return false;
            }

            @Override
            public Iterable<KeyPair> loadClientIdentities(
                    SessionContext session, NamedResource location, FilePasswordProvider provider) {
                return Collections.emptyList();
            }
        });
        return client;
    }

    @Test
    public void testPasswordOnlyAuthSucceeds() throws Exception {
        try (SshClient client = createClient()) {
            client.start();
            try (ClientSession session = client.connect("test", "localhost", SSH_PORT)
                    .verify(10_000).getClientSession()) {
                session.addPasswordIdentity(SERVER_PASSWORD);
                session.auth().verify(10_000);
                Assertions.assertThat(session.isAuthenticated()).isTrue();
            } finally {
                client.stop();
            }
        }
    }

    @Test
    public void testPublicKeyOnlyAuthSucceeds() throws Exception {
        try (SshClient client = createClient()) {
            client.start();
            try (ClientSession session = client.connect("test", "localhost", SSH_PORT)
                    .verify(10_000).getClientSession()) {
                // No password fallback: public key authentication alone must
                // carry this login.
                session.addPublicKeyIdentity(TEST_KEY_PAIR);
                session.auth().verify(10_000);
                Assertions.assertThat(session.isAuthenticated())
                        .as("Public key authentication alone must succeed")
                        .isTrue();
            } finally {
                client.stop();
            }
        }
    }

    @Test
    public void testCorrectKeyWithWrongPasswordSucceeds() throws Exception {
        try (SshClient client = createClient()) {
            client.start();
            try (ClientSession session = client.connect("test", "localhost", SSH_PORT)
                    .verify(10_000).getClientSession()) {
                // Either method is sufficient: a valid key wins even when the
                // password identity is wrong.
                session.addPublicKeyIdentity(TEST_KEY_PAIR);
                session.addPasswordIdentity("wrong-password");
                session.auth().verify(10_000);
                Assertions.assertThat(session.isAuthenticated())
                        .as("A valid key must authenticate even with a wrong password")
                        .isTrue();
            } finally {
                client.stop();
            }
        }
    }

    @Test
    public void testWrongCredentialsFail() throws Exception {
        try (SshClient client = createClient()) {
            client.start();
            try (ClientSession session = client.connect("test", "localhost", SSH_PORT)
                    .verify(10_000).getClientSession()) {
                session.addPublicKeyIdentity(WRONG_KEY_PAIR);
                session.addPasswordIdentity("wrong-password");
                Assertions.assertThatThrownBy(() -> session.auth().verify(10_000))
                        .as("Authentication with wrong credentials should fail")
                        .isInstanceOf(Exception.class);
            } finally {
                client.stop();
            }
        }
    }

    @CommandDefinition(name = "hello", description = "Say hello")
    public static class HelloCommand implements Command<CommandInvocation> {

        @Override
        public CommandResult execute(CommandInvocation invocation) {
            invocation.println("Hello!");
            return CommandResult.SUCCESS;
        }
    }

    @CommandDefinition(name = "goodbye", description = "Say goodbye")
    public static class GoodbyeCommand implements Command<CommandInvocation> {

        @Override
        public CommandResult execute(CommandInvocation invocation) {
            invocation.println("Goodbye!");
            return CommandResult.SUCCESS;
        }
    }
}
