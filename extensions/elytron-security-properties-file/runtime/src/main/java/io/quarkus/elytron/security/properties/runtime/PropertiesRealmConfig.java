package io.quarkus.elytron.security.properties.runtime;

import io.quarkus.runtime.annotations.ConfigGroup;
import io.smallrye.config.WithDefault;

/**
 * A configuration object for a properties resource based realm configuration,
 * {@linkplain org.wildfly.security.auth.realm.LegacyPropertiesSecurityRealm}
 * It consists of a users.properties that has the format:
 * user1=password1
 * user2=password2
 *
 * and a roles.properties that has the format:
 * user1=role1,role2,...,roleN1
 * user2=role21,role2,...,roleN2
 */
@ConfigGroup
public interface PropertiesRealmConfig {

    /**
     * The realm name. This is used when generating a hashed password
     */
    @WithDefault("Quarkus")
    String realmName();

    /**
     * Determine whether security via the file realm is enabled.
     */
    @WithDefault("false")
    boolean enabled();

    /**
     * If the passwords are stored in the users properties file as plain text, e.g. {@code alice=AlicesSecretPassword}.
     * If this is false (the default) then it is expected that each password is the hexadecimal MD5 digest of
     * {@code username ":" realm ":" password}, where {@code realm} is the value of {@code realm-name}.
     * <p>
     * For example, on a Unix-like system we can produce the expected hash for Alice logging in to the Quarkus realm with
     * password AlicesSecretPassword using {@code echo -n "alice:Quarkus:AlicesSecretPassword" | md5sum}, and thus set
     * {@code alice=a2a1...} (full hash output abbreviated here) in the users properties file.
     * This realm supports no other digest algorithm.
     */
    @WithDefault("false")
    boolean plainText();

    /**
     * Classpath resource name of properties file containing user to password mappings. See
     * <a href="https://quarkus.io/guides/security-properties#users-properties">Users.properties</a>.
     */
    @WithDefault("users.properties")
    String users();

    /**
     * Classpath resource name of properties file containing user to role mappings. See
     * <a href="https://quarkus.io/guides/security-properties#roles-properties">Roles.properties</a>.
     */
    @WithDefault("roles.properties")
    String roles();

    static String help() {
        return "{enabled,users,roles,realm-name,plain-text}";
    }

    String toString();
}
