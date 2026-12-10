package io.quarkus.aesh.ssh.deployment;

import java.security.KeyPair;
import java.util.Collections;
import java.util.concurrent.TimeoutException;

import org.aesh.command.Command;
import org.aesh.command.CommandDefinition;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;
import org.aesh.command.option.Option;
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
import io.smallrye.certs.Format;
import io.smallrye.certs.junit5.Certificate;
import io.smallrye.certs.junit5.Certificates;

/**
 * Tests SSH public key authentication for the aesh SSH extension.
 * <p>
 * Configures keys-only authentication (no password), so these tests prove the
 * key path end to end: the correct key is the only way in, and password
 * authentication is rejected outright — the server does not even advertise
 * the password method since aesh-readline 3.19.3
 * (aeshell/aesh-readline#422).
 */
@Certificates(baseDir = SshTestKeys.CERT_DIR, certificates = {
        @Certificate(name = SshTestKeys.TEST_KEY_NAME, formats = Format.PEM),
        @Certificate(name = SshTestKeys.WRONG_KEY_NAME, formats = Format.PEM)
})
public class AeshSshPublicKeyAuthTest {

    private static final int SSH_PORT = 12226;

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(
                    HelloCommand.class,
                    GoodbyeCommand.class,
                    // The test class runs in both the JUnit and the Quarkus
                    // classloader; SshTestKeys must be on the application
                    // classpath for the second load to see it.
                    SshTestKeys.class))
            .overrideConfigKey("quarkus.aesh.ssh.port", String.valueOf(SSH_PORT))
            .overrideConfigKey("quarkus.aesh.ssh.authorized-keys-file",
                    SshTestKeys.authorizedKeysFile(SshTestKeys.TEST_KEY_NAME))
            .setBeforeAllCustomizer(() -> SshTestKeys.writeAuthorizedKeys(SshTestKeys.TEST_KEY_NAME));

    private static SshClient createClient() {
        SshClient client = SshClient.setUpDefaultClient();
        client.setServerKeyVerifier(AcceptAllServerKeyVerifier.INSTANCE);
        // Prevent loading key identities from ~/.ssh/ (avoids failures with
        // encrypted keys on the developer's machine). Session-level identities
        // added via addPublicKeyIdentity are not affected.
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
    public void testCorrectKeySucceeds() throws Exception {
        try (SshClient client = createClient()) {
            client.start();

            try (ClientSession session = client.connect("test", "localhost", SSH_PORT)
                    .verify(10_000).getClientSession()) {
                session.addPublicKeyIdentity(SshTestKeys.keyPair(SshTestKeys.TEST_KEY_NAME));
                session.auth().verify(10_000);
                Assertions.assertThat(session.isAuthenticated()).isTrue();
            } finally {
                client.stop();
            }
        }
    }

    @Test
    public void testWrongKeyFails() throws Exception {
        try (SshClient client = createClient()) {
            client.start();

            try (ClientSession session = client.connect("test", "localhost", SSH_PORT)
                    .verify(10_000).getClientSession()) {
                session.addPublicKeyIdentity(SshTestKeys.keyPair(SshTestKeys.WRONG_KEY_NAME));
                Assertions.assertThatThrownBy(() -> session.auth().verify(10_000))
                        .as("Authentication with wrong key should fail")
                        .isInstanceOf(Exception.class);
            } finally {
                client.stop();
            }
        }
    }

    @Test
    public void testPasswordIsRejectedWhenOnlyKeysAreConfigured() throws Exception {
        try (SshClient client = createClient()) {
            client.start();

            try (ClientSession session = client.connect("test", "localhost", SSH_PORT)
                    .verify(10_000).getClientSession()) {
                // Keys-only server: no password was ever configured, so the
                // password must not authenticate (historically any password
                // was accepted in this configuration, see aeshell/aesh-readline#422).
                // The connection itself is verified above, so a failure here
                // must be an immediate authentication rejection, not a
                // timeout pointing at a wedged server.
                session.addPasswordIdentity("any-password");
                Assertions.assertThatThrownBy(() -> session.auth().verify(10_000))
                        .as("Password authentication must be rejected when only "
                                + "authorized-keys-file is configured")
                        .isInstanceOf(Exception.class)
                        .isNotInstanceOf(TimeoutException.class);
            } finally {
                client.stop();
            }
        }
    }

    @CommandDefinition(name = "hello", description = "Say hello")
    public static class HelloCommand implements Command<CommandInvocation> {

        @Option(shortName = 'n', name = "name", defaultValue = "World")
        String name;

        @Override
        public CommandResult execute(CommandInvocation invocation) {
            invocation.println("Hello " + name + "!");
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
