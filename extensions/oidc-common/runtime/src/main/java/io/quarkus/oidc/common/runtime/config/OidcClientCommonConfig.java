package io.quarkus.oidc.common.runtime.config;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import io.quarkus.runtime.annotations.ConfigDocMapKey;
import io.quarkus.runtime.annotations.ConfigDocSection;
import io.quarkus.runtime.annotations.ConfigGroup;
import io.smallrye.config.WithDefault;

@ConfigGroup
public interface OidcClientCommonConfig extends OidcCommonConfig {
    /**
     * The OIDC token endpoint that issues access and refresh tokens;
     * specified as a relative path or absolute URL.
     * Set if {@link #discoveryEnabled} is `false` or a discovered token endpoint path must be customized.
     */
    Optional<String> tokenPath();

    /**
     * The relative path or absolute URL of the OIDC token revocation endpoint.
     */
    Optional<String> revokePath();

    /**
     * The client id of the application. Each application has a client id that is used to identify the application.
     * Setting the client id is not required if {@link #applicationType} is `service` and no token introspection is required.
     * <p>
     * If this property is set to an HTTPS URL, the
     * <a href="https://datatracker.ietf.org/doc/html/draft-ietf-oauth-client-id-metadata-document">OAuth Client ID
     * Metadata Document</a> registration is activated. In this mode, Quarkus serves a metadata document at the URL path
     * derived from the client id, allowing the authorization server to discover the client configuration without
     * prior registration. The {@link #clientName()} property must also be set in this case.
     * This option is only supported by the OIDC extension.
     */
    Optional<String> clientId();

    /**
     * The client name of the application. It is meant to represent a human readable description of the application which you
     * may provide when an application (client) is registered in an OpenId Connect provider's dashboard.
     * For example, you can set this property to have more informative log messages which record an activity of the given
     * client.
     */
    Optional<String> clientName();

    /**
     * Different authentication options for OIDC client to access OIDC token and other secured endpoints.
     */
    @ConfigDocSection
    Credentials credentials();

    /**
     * Credentials used by OIDC client to authenticate to OIDC token and other secured endpoints.
     */
    interface Credentials {

        /**
         * The client secret used by the `client_secret_basic` authentication method.
         * Must be set unless a secret is set in {@link #clientSecret} or {@link #jwt} client authentication is required.
         * You can use `client-secret.value` instead, but both properties are mutually exclusive.
         */
        Optional<io.smallrye.config.Secret<String>> secret();

        /**
         * The client secret used by the `client_secret_basic` (default), `client_secret_post`, or `client_secret_jwt`
         * authentication methods.
         * Note that a `secret.value` property can be used instead to support the `client_secret_basic` method
         * but both properties are mutually exclusive.
         */
        Secret clientSecret();

        /**
         * Client JSON Web Token (JWT) authentication methods
         */
        Jwt jwt();

        /**
         * If true, client credentials are also sent to OIDC discovery and JWKS endpoints, which normally
         * do not require authentication.
         * Enable this when the OIDC provider enforces authenticated access to these endpoints.
         * <p>
         * One of the following authentication methods must be used when this property is enabled:
         * <ul>
         * <li>{@code client_secret_basic} — {@code Authorization: Basic} header</li>
         * <li>JWT bearer ({@code jwt.source=bearer}) — {@code Authorization: Bearer} header</li>
         * </ul>
         */
        @WithDefault("false")
        boolean forAllEndpoints();

        /**
         * Client attestation authentication method.
         * This option is currently only supported by the OIDC extension.
         */
        Attestation attestation();

        /**
         * Supports the client authentication methods that involve sending a client secret.
         *
         * @see <a href=
         *      "https://openid.net/specs/openid-connect-core-1_0.html#ClientAuthentication">https://openid.net/specs/openid-connect-core-1_0.html#ClientAuthentication</a>
         */
        interface Secret {

            enum Method {
                /**
                 * `client_secret_basic` (default): The client id and secret are submitted with the HTTP Authorization Basic
                 * scheme, as configured.
                 */
                BASIC,

                /**
                 * `client_secret_basic` with the RFC 6749 encoding: The client id and secret are submitted with the HTTP
                 * Authorization Basic scheme, and both are encoded with the `application/x-www-form-urlencoded` algorithm
                 * before they are joined and Base64-encoded, as RFC 6749, section 2.3.1 requires. Use it when the client id
                 * or secret contains characters that this encoding changes, such as `+`, `%` or `&`, and the OpenID Connect
                 * provider decodes them, for example, Keycloak 20.0.0 and later.
                 */
                BASIC_URL_ENCODED,

                /**
                 * `client_secret_post`: The client id and secret are submitted as the `client_id` and `client_secret`
                 * form parameters.
                 */
                POST,

                /**
                 * `client_secret_jwt`: The client id and generated JWT secret are submitted as the `client_id` and
                 * `client_secret`
                 * form parameters.
                 */
                POST_JWT,

                /**
                 * client id and secret are submitted as HTTP query parameters. This option is only supported by the OIDC
                 * extension.
                 */
                QUERY
            }

            /**
             * The client secret value. This value is ignored if `credentials.secret` is set.
             * Must be set unless a secret is set in {@link #clientSecret} or {@link #jwt} client authentication is required.
             */
            Optional<io.smallrye.config.Secret<String>> value();

            /**
             * The Secret CredentialsProvider.
             */
            Provider provider();

            /**
             * The authentication method.
             * If the `clientSecret.value` secret is set, this method is `basic` by default.
             */
            Optional<Method> method();

        }

        /**
         * Supports the client authentication `client_secret_jwt` and `private_key_jwt` methods, which involves sending a JWT
         * token assertion signed with a client secret or private key.
         * JWT Bearer client authentication is also supported.
         *
         * @see <a href=
         *      "https://openid.net/specs/openid-connect-core-1_0.html#ClientAuthentication">https://openid.net/specs/openid-connect-core-1_0.html#ClientAuthentication</a>
         */
        interface Jwt {

            enum Source {
                /**
                 * JWT token is generated by the OIDC provider client to support
                 * `client_secret_jwt` and `private_key_jwt` authentication methods.
                 */
                CLIENT,
                /**
                 * JWT bearer token is used as a client assertion: https://www.rfc-editor.org/rfc/rfc7523#section-2.2.
                 * The OIDC client extension can also use it as a JWT bearer grant assertion if the `assertion` property is
                 * enabled: https://www.rfc-editor.org/rfc/rfc7523#section-2.1.
                 */
                BEARER,
                /**
                 * SPIFFE SVID token is used as a client assertion: urn:ietf:params:oauth:client-assertion-type:jwt-spiffe
                 * The OIDC client extension can also use it as a JWT bearer grant assertion if the `assertion` property is
                 * enabled: https://www.rfc-editor.org/rfc/rfc7523#section-2.1.
                 */
                SPIFFE_JWT
            }

            /**
             * JWT token source: token is generated by the OIDC provider client or is an existing JWT bearer or SPIFFE SVID
             * token.
             */
            @WithDefault("client")
            Source source();

            /**
             * Path to a file with a JWT bearer token that should be used as a client assertion.
             * This path can only be set when JWT source ({@link #source()}) is set to {@link Source#BEARER}.
             */
            Optional<Path> tokenPath();

            /**
             * If provided, indicates that JWT is signed using a secret key.
             * It is mutually exclusive with {@link #key}, {@link #keyFile} and {@link #keyStore} properties.
             */
            Optional<io.smallrye.config.Secret<String>> secret();

            /**
             * If provided, indicates that JWT is signed using a secret key provided by Secret CredentialsProvider.
             */
            Provider secretProvider();

            /**
             * String representation of a private key. If provided, indicates that JWT is signed using a private key in PEM or
             * JWK format.
             * It is mutually exclusive with {@link #secret}, {@link #keyFile} and {@link #keyStore} properties.
             * You can use the {@link #signatureAlgorithm} property to override the default key algorithm, `RS256`.
             */
            Optional<io.smallrye.config.Secret<String>> key();

            /**
             * If provided, indicates that JWT is signed using a private key in PEM or JWK format.
             * It is mutually exclusive with {@link #secret}, {@link #key} and {@link #keyStore} properties.
             * You can use the {@link #signatureAlgorithm} property to override the default key algorithm, `RS256`.
             */
            Optional<String> keyFile();

            /**
             * If provided, indicates that JWT is signed using a private key from a keystore.
             * It is mutually exclusive with {@link #secret}, {@link #key} and {@link #keyFile} properties.
             */
            Optional<String> keyStoreFile();

            /**
             * A parameter to specify the password of the keystore file.
             */
            Optional<io.smallrye.config.Secret<String>> keyStorePassword();

            /**
             * The private key id or alias.
             */
            Optional<String> keyId();

            /**
             * The private key password.
             */
            Optional<io.smallrye.config.Secret<String>> keyPassword();

            /**
             * String representation of a public key in PEM format.
             * Ignored unless the {@link OidcClientCommonConfig#clientId() client-id} is an HTTPS URL activating
             * the <a href="https://datatracker.ietf.org/doc/html/draft-ietf-oauth-client-id-metadata-document">Client ID
             * Metadata Document</a> registration, and a private key ({@link #key}, {@link #keyFile}, or
             * {@link #keyStoreFile}) is also configured.
             * The public key is published in the metadata document {@code jwks} property and
             * {@code token_endpoint_auth_method} is set to {@code private_key_jwt}.
             * This option is only supported by the OIDC extension.
             */
            Optional<String> publicKey();

            /**
             * Path to a file containing the public key in PEM format.
             * Both public keys and certificates are accepted.
             * Ignored unless the {@link OidcClientCommonConfig#clientId() client-id} is an HTTPS URL activating
             * the <a href="https://datatracker.ietf.org/doc/html/draft-ietf-oauth-client-id-metadata-document">Client ID
             * Metadata Document</a> registration, and a private key ({@link #key}, {@link #keyFile}, or
             * {@link #keyStoreFile}) is also configured.
             * The public key is published in the metadata document {@code jwks} property and
             * {@code token_endpoint_auth_method} is set to {@code private_key_jwt}.
             * This option is only supported by the OIDC extension.
             */
            Optional<String> publicKeyFile();

            /**
             * The JWT audience ({@code aud}) claim value.
             * By default, the audience is set to the address of the OpenId Connect Provider's token endpoint.
             * When the JWT {@link #source()} is {@link Source#SPIFFE_JWT}, the audience defaults to the
             * {@link OidcCommonConfig#authServerUrl() auth-server-url} instead.
             * When the SPIFFE JWT-SVID token is used as a JWT bearer grant assertion, see {@link #assertion()}, the
             * audience defaults to the audiences configured with the {@code quarkus.spiffe-client.audiences} property,
             * if any, and to the {@code auth-server-url} otherwise.
             * Set this property explicitly if the OIDC provider expects a different audience, for example, if its
             * issuer URL differs from the {@code auth-server-url}.
             */
            Optional<String> audience();

            /**
             * Whether to keep a trailing slash `/` in the {@link #audience()} value.
             */
            @WithDefault("false")
            boolean keepAudienceTrailingSlash();

            /**
             * The key identifier of the signing key added as a JWT `kid` header.
             */
            Optional<String> tokenKeyId();

            /**
             * The issuer of the signing key added as a JWT `iss` claim. The default value is the client id.
             */
            Optional<String> issuer();

            /**
             * Subject of the signing key added as a JWT `sub` claim The default value is the client id.
             */
            Optional<String> subject();

            /**
             * Additional claims.
             */
            @ConfigDocMapKey("claim-name")
            Map<String, String> claims();

            /**
             * The signature algorithm used for the {@link #keyFile} property.
             * Supported values: `RS256` (default), `RS384`, `RS512`, `PS256`, `PS384`, `PS512`, `ES256`, `ES384`, `ES512`,
             * `HS256`, `HS384`, `HS512`.
             */
            Optional<String> signatureAlgorithm();

            /**
             * The JWT lifespan in seconds. This value is added to the time at which the JWT was issued to calculate the
             * expiration time.
             */
            @WithDefault("10")
            int lifespan();

            /**
             * If true then the client authentication token is a JWT bearer grant assertion. Instead of producing
             * 'client_assertion'
             * and 'client_assertion_type' form properties, only 'assertion' is produced.
             * It applies to the JWT token generated by the OIDC client and to the existing JWT bearer or SPIFFE SVID
             * token, see {@link #source()}.
             * The JWT bearer grant type must be used when this property is enabled.
             * This option is only supported by the OIDC client extension.
             */
            @WithDefault("false")
            boolean assertion();

        }

        /**
         * Configures attestation-based client authentication.
         * Only EC (Elliptic Curve) signature algorithms are currently supported: {@code ES256}, {@code ES384}, {@code ES512}.
         */
        interface Attestation {

            enum AttestationSignatureAlgorithm {
                ES256,
                ES384,
                ES512
            }

            /**
             * Enable attestation-based client authentication.
             */
            @WithDefault("false")
            boolean enabled();

            /**
             * The EC signature algorithm used for proof-of-possession (PoP) JWTs
             * and self-attested attestation JWTs.
             * Custom attesters may use different algorithms for signing attestation JWTs.
             */
            @WithDefault("ES256")
            AttestationSignatureAlgorithm signatureAlgorithm();

        }

        /**
         * CredentialsProvider, which provides a client secret.
         */
        interface Provider {

            /**
             * The CredentialsProvider bean name, which should only be set if more than one CredentialsProvider is
             * registered
             */
            Optional<String> name();

            /**
             * The CredentialsProvider keyring name.
             * The keyring name is only required when the CredentialsProvider being
             * used requires the keyring name to look up the secret, which is often the case when a CredentialsProvider is
             * shared by multiple extensions to retrieve credentials from a more dynamic source like a vault instance or secret
             * manager
             */
            Optional<String> keyringName();

            /**
             * The CredentialsProvider client secret key
             */
            Optional<String> key();

        }
    }

}
