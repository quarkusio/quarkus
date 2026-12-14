package io.quarkus.elytron.security.properties.runtime;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.Provider;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

import org.jboss.logging.Logger;
import org.wildfly.common.iteration.ByteIterator;
import org.wildfly.security.auth.realm.LegacyPropertiesSecurityRealm;
import org.wildfly.security.auth.realm.SimpleMapBackedSecurityRealm;
import org.wildfly.security.auth.realm.SimpleRealmEntry;
import org.wildfly.security.auth.server.NameRewriter;
import org.wildfly.security.auth.server.SecurityRealm;
import org.wildfly.security.authz.Attributes;
import org.wildfly.security.authz.MapAttributes;
import org.wildfly.security.credential.Credential;
import org.wildfly.security.credential.PasswordCredential;
import org.wildfly.security.password.Password;
import org.wildfly.security.password.PasswordFactory;
import org.wildfly.security.password.WildFlyElytronPasswordProvider;
import org.wildfly.security.password.interfaces.ClearPassword;
import org.wildfly.security.password.spec.DigestPasswordSpec;

import io.quarkus.runtime.util.ClassPathUtils;

public class ElytronPropertiesFileRecorder {

    private static final Logger log = Logger.getLogger(ElytronPropertiesFileRecorder.class);

    private static final Provider[] PROVIDERS = new Provider[] { new WildFlyElytronPasswordProvider() };

    /**
     * Open the user.properties and roles.properties files and pass their streams to the consumer
     *
     * @param propertiesConfig - properties config
     * @param consumer - receives the users stream and the roles stream
     * @throws Exception
     */
    private static void loadRealm(SecurityUsersConfig propertiesConfig, BiConsumer<InputStream, InputStream> consumer)
            throws Exception {
        try {
            PropertiesRealmConfig config = propertiesConfig.file();
            log.debugf("loadRealm, config=%s", config);
            log.debugf("Trying to loader users: /%s", config.users());
            URL users;
            Path p = Paths.get(config.users());
            if (Files.exists(p)) {
                users = p.toUri().toURL();
            } else {
                users = Thread.currentThread().getContextClassLoader().getResource(config.users());
            }
            log.debugf("users: %s", users);
            log.debugf("Trying to loader roles: %s", config.roles());
            URL roles;
            p = Paths.get(config.roles());
            if (Files.exists(p)) {
                roles = p.toUri().toURL();
            } else {
                roles = Thread.currentThread().getContextClassLoader().getResource(config.roles());
            }
            log.debugf("roles: %s", roles);
            if (users == null && roles == null) {
                String msg = String.format(
                        "No PropertiesRealmConfig users/roles settings found. Configure the quarkus.security.file.%s properties",
                        PropertiesRealmConfig.help());
                throw new IllegalStateException(msg);
            }
            ClassPathUtils.consumeStream(users, usersStream -> {
                try {
                    ClassPathUtils.consumeStream(roles, rolesStream -> {
                        consumer.accept(usersStream, rolesStream);
                    });
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Load the embedded user and role information into the {@linkplain SecurityRealm}.
     */
    private static void loadEmbeddedRealm(SecurityRealm realm, MPRealmRuntimeConfig runtimeConfig,
            SecurityUsersConfig propertiesConfig) {
        MPRealmConfig config = propertiesConfig.embedded();
        log.debugf("loadRealm, config=%s", config);
        SecurityRealm secRealm = realm;
        if (!(secRealm instanceof SimpleMapBackedSecurityRealm memRealm)) {
            return;
        }
        memRealm.setIdentityMap(identityMap(runtimeConfig.users(), runtimeConfig.roles(), runtimeConfig.plainText(),
                runtimeConfig.algorithm(), config.realmName()));
    }

    /**
     * Build the identity map of a {@linkplain SimpleMapBackedSecurityRealm} from user to password and user to roles
     * mappings.
     *
     * @param userInfo - user to password (clear text or hex encoded hash) mapping
     * @param roleInfo - user to comma separated roles mapping
     * @param plainText - whether the passwords are clear text
     * @param algorithm - the digest algorithm of the hashed passwords, ignored when {@code plainText} is true
     * @param realmName - the realm name the hashed passwords were computed with
     * @return the identity map
     */
    private static Map<String, SimpleRealmEntry> identityMap(Map<String, String> userInfo, Map<String, String> roleInfo,
            boolean plainText, DigestAlgorithm algorithm, String realmName) {
        HashMap<String, SimpleRealmEntry> identityMap = new HashMap<>();
        log.debugf("UserInfoMap: %s%n", userInfo);
        log.debugf("RoleInfoMap: %s%n", roleInfo);
        for (Map.Entry<String, String> userPasswordEntry : userInfo.entrySet()) {
            Password password;
            String user = userPasswordEntry.getKey();

            if (plainText) {
                password = ClearPassword.createRaw(ClearPassword.ALGORITHM_CLEAR,
                        userPasswordEntry.getValue().toCharArray());
            } else {
                try {
                    byte[] hashed = ByteIterator.ofBytes(userPasswordEntry.getValue().getBytes(StandardCharsets.UTF_8))
                            .asUtf8String().hexDecode().drain();

                    password = PasswordFactory
                            .getInstance(algorithm.getName(),
                                    new WildFlyElytronPasswordProvider())
                            .generatePassword(new DigestPasswordSpec(user, realmName, hashed));
                } catch (Exception e) {
                    throw new RuntimeException("Unable to register password for user:" + user
                            + " make sure it is a valid hex encoded "
                            + algorithm.getName().toUpperCase() + " hash", e);
                }
            }

            PasswordCredential passwordCred = new PasswordCredential(password);
            List<Credential> credentials = new ArrayList<>();
            credentials.add(passwordCred);
            String rawRoles = roleInfo.get(user);
            String[] roles = rawRoles != null ? rawRoles.split(",") : new String[0];
            Attributes attributes = new MapAttributes();
            for (String role : roles) {
                attributes.addLast("groups", role);
            }
            SimpleRealmEntry entry = new SimpleRealmEntry(credentials, attributes);
            identityMap.put(user, entry);
            log.debugf("Added user(%s), roles=%s%n", user, attributes.get("groups"));
        }
        return identityMap;
    }

    private static Map<String, String> loadProperties(InputStream stream) {
        Properties properties = new Properties();
        if (stream != null) {
            try {
                properties.load(stream);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        Map<String, String> map = new HashMap<>();
        for (String name : properties.stringPropertyNames()) {
            map.put(name, properties.getProperty(name).trim());
        }
        return map;
    }

    /**
     * Create the properties files realm and load the users and roles properties files into it. Plain text passwords
     * use a {@linkplain LegacyPropertiesSecurityRealm}. Hashed passwords use a {@linkplain SimpleMapBackedSecurityRealm}
     * filled with digest passwords of the configured algorithm.
     *
     * @param propertiesConfig - properties config
     * @return - the SecurityRealm
     * @throws Exception
     */
    public static SecurityRealm createRealm(SecurityUsersConfig propertiesConfig) throws Exception {
        PropertiesRealmConfig config = propertiesConfig.file();
        log.debugf("createRealm, config=%s", config);

        Supplier<Provider[]> providers = new Supplier<Provider[]>() {
            @Override
            public Provider[] get() {
                return PROVIDERS;
            }
        };
        if (config.plainText()) {
            LegacyPropertiesSecurityRealm realm = LegacyPropertiesSecurityRealm.builder()
                    .setDefaultRealm(config.realmName())
                    .setProviders(providers)
                    .setPlainText(true)
                    .build();
            loadRealm(propertiesConfig, (usersStream, rolesStream) -> {
                try {
                    realm.load(usersStream, rolesStream);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
            return realm;
        }
        var realm = new SimpleMapBackedSecurityRealm(NameRewriter.IDENTITY_REWRITER, providers);
        loadRealm(propertiesConfig, (usersStream, rolesStream) -> {
            realm.setIdentityMap(identityMap(loadProperties(usersStream), loadProperties(rolesStream), false,
                    config.algorithm(), config.realmName()));
        });
        return realm;
    }

    /**
     * Create a security realm value for a {@linkplain SimpleMapBackedSecurityRealm}
     *
     * @return - the SecurityRealm
     * @throws Exception
     */
    public static SecurityRealm createEmbeddedRealm(SecurityUsersConfig propertiesConfig, MPRealmRuntimeConfig runtimeConfig)
            throws Exception {
        MPRealmConfig config = propertiesConfig.embedded();
        log.debugf("createRealm, config=%s", config);

        Supplier<Provider[]> providers = new Supplier<Provider[]>() {
            @Override
            public Provider[] get() {
                return PROVIDERS;
            }
        };
        var realm = new SimpleMapBackedSecurityRealm(NameRewriter.IDENTITY_REWRITER, providers);
        loadEmbeddedRealm(realm, runtimeConfig, propertiesConfig);
        return realm;
    }
}
