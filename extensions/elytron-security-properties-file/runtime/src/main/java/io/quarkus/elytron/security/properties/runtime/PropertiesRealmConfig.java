package io.quarkus.elytron.security.properties.runtime;

import org.wildfly.security.password.interfaces.DigestPassword;

import io.quarkus.runtime.annotations.ConfigGroup;
import io.smallrye.config.WithDefault;

/**
 * A configuration object for a properties resource based realm configuration,
 * {@linkplain org.wildfly.security.auth.realm.LegacyPropertiesSecurityRealm} for plain text passwords and
 * {@linkplain org.wildfly.security.auth.realm.SimpleMapBackedSecurityRealm} for hashed passwords.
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
     * If the properties are stored in plain text. If this is false (the default) then it is expected
     * that the passwords are hashed as per the {@code algorithm} config property.
     */
    @WithDefault("false")
    boolean plainText();

    /**
     * The algorithm with which the passwords in the users file are hashed. The realm expects a password prepended with
     * the username and the realm name, in the form ALG( username ":" realm ":" password ) in hexadecimal format.
     * <p>
     * For example, on a Unix-like system we can produce the expected hash for user scott logging in to the Quarkus
     * realm with password jb0ss and {@code quarkus.security.users.file.algorithm=digest-sha-256} using
     * {@code echo -n "scott:Quarkus:jb0ss" | sha256sum}, and store {@code scott=5e3bb...4163} in the users file
     * (full hash output abbreviated here).
     * This property is ignored if {@code plainText} is true.
     */
    @WithDefault(DigestPassword.ALGORITHM_DIGEST_MD5)
    DigestAlgorithm algorithm();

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
        return "{enabled,users,roles,realm-name,plain-text,algorithm}";
    }

    String toString();
}
