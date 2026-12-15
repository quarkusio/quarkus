package io.quarkus.vertx.http.runtime.security;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import javax.naming.InvalidNameException;
import javax.naming.ldap.LdapName;
import javax.naming.ldap.Rdn;
import javax.security.auth.x500.X500Principal;

import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.request.AuthenticationRequest;
import io.quarkus.vertx.http.runtime.AuthRuntimeConfig;
import io.quarkus.vertx.http.runtime.FormAuthConfig;
import io.quarkus.vertx.http.runtime.cors.CORSConfig;
import io.smallrye.config.ConfigInstanceBuilder;
import io.vertx.core.internal.net.RFC3986;
import io.vertx.ext.web.RoutingContext;

public final class HttpSecurityUtils {
    // keep in sync with QuarkusPermissionSecurityIdentityAugmentor
    public final static String ROUTING_CONTEXT_ATTRIBUTE = "quarkus.http.routing.context";
    static final String SECURITY_IDENTITIES_ATTRIBUTE = "io.quarkus.security.identities";
    static final String COMMON_NAME = "CN";
    private static final String AUTHENTICATION_FAILURE_KEY = "io.quarkus.vertx.http.runtime.security#authentication-failure";

    private HttpSecurityUtils() {

    }

    /**
     * Removes matrix parameters from the path.
     * <p>
     * The path may contain one or more path segments separated by a forward slash `/`.
     * Each path segment may contain matrix parameters that are separated from the path value
     * by a semicolon ';' character.
     * <p>
     * When the current path segment contains a semicolon ';', it has all its data
     * removed starting from this semicolon character.
     * <p>
     * For example, passing both `/a;/b;` and `/a;a1=1;a2=2/b;b1=1;b2=2` paths to this function
     * produces the `/a/b` path.
     * <p>
     *
     * @param path the path that may contain matrix parameters.
     * @return the path without the matrix parameters.
     */
    public static String pathWithoutMatrixParams(String path) {
        if (path.indexOf(';') == -1) {
            return path;
        }
        StringBuilder sb = new StringBuilder(path.length());
        boolean inMatrix = false;
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c == ';') {
                inMatrix = true;
            } else if (c == '/') {
                inMatrix = false;
                sb.append(c);
            } else if (!inMatrix) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * Fully normalizes a request path to its canonical form, closing the gap between
     * the security layer's partial decoding and downstream handlers' full decoding.
     * <p>
     * Transformations applied in order:
     * <ol>
     * <li>Strip matrix parameters using literal semicolons: before decoding so that
     * encoded characters inside matrix param values (e.g. {@code %2F}) are removed
     * along with the parameter and cannot create fake path segments</li>
     * <li>Decode percent-encoded characters, preserving {@code %2F} ({@code /}): an
     * encoded slash is data, not a path separator (RFC 3986), and decoding it would
     * create path segments that do not exist in the original request</li>
     * <li>Strip matrix parameters again: catches encoded semicolons ({@code %3B})
     * that were decoded to {@code ;} in the previous step. This is safe because
     * {@code %2F} was not decoded, so no decoded slash can prematurely exit matrix
     * mode and produce a traversal path. Handlers that decode {@code %2F} are covered
     * by {@link #decodedSlashPath(String)}</li>
     * <li>Remove null bytes</li>
     * <li>Normalize backslashes to forward slashes</li>
     * <li>Resolve dot segments ({@code .} and {@code ..})</li>
     * </ol>
     *
     * @param path the path from {@link RoutingContext#normalizedPath()}
     * @return the fully normalized path
     */
    public static String normalizePath(String path) {
        path = pathWithoutMatrixParams(path);
        while (path.indexOf('%') >= 0) {
            String decoded = decodePercent(path);
            if (decoded.equals(path)) {
                break;
            }
            path = decoded;
        }
        path = pathWithoutMatrixParams(path);
        if (path.indexOf('\0') >= 0) {
            path = path.replace("\0", "");
        }
        if (path.indexOf('\\') >= 0) {
            path = path.replace('\\', '/');
        }
        if (path.indexOf('.') >= 0 || path.indexOf("//") >= 0) {
            path = RFC3986.removeDotSegments(path);
        }
        return path;
    }

    /**
     * Returns the path that handlers which decode every percent-encoded character, including {@code %2F},
     * resolve, for example a Vert.x {@code StaticHandler}. Unlike {@link #normalizePath(String)}, {@code %2F}
     * is decoded before matrix parameters are removed, so that in {@code /public%3Bx%2F..%2Fsecret/f.txt}
     * the decoded {@code %3B} does not remove {@code ..%2Fsecret} together with the matrix parameter.
     *
     * @param path the path from {@link RoutingContext#normalizedPath()}
     * @return the normalized path with encoded slashes decoded, or null if the path contains no encoded slash
     *         at any encoding depth
     */
    public static String decodedSlashPath(String path) {
        if (!containsEncodedSlash(fullyDecode(path, true))) {
            return null;
        }
        return normalizePath(fullyDecode(path, false));
    }

    /**
     * Returns the request path without matrix parameters, with percent-encoded characters other than
     * {@code %2F} decoded once. This is the path that the REST layers dispatch on, with the data
     * characters that a resource receives: {@code /caf%C3%A9/x} becomes {@code /café/x} while
     * {@code /pub2%3Bx/hello} becomes {@code /pub2;x/hello}, since matrix parameters are removed
     * before the decoding.
     *
     * @param path the path from {@link RoutingContext#normalizedPath()}
     * @return the request path without matrix parameters, decoded once
     */
    public static String decodedRouterPath(String path) {
        return decodePercent(pathWithoutMatrixParams(path));
    }

    /**
     * Checks whether the request path without matrix parameters still contains an encoded semicolon, at any
     * encoding depth, as in {@code /api2/public%3Bx}. The REST layers keep it as data while path matchers
     * that decode before matching treat it as a matrix parameter delimiter.
     *
     * @param path the path from {@link RoutingContext#normalizedPath()}
     * @return true if the path without matrix parameters decodes to a path containing a semicolon
     */
    public static boolean containsEncodedSemicolon(String path) {
        if (path.indexOf('%') < 0) {
            return false;
        }
        return fullyDecode(pathWithoutMatrixParams(path), true).indexOf(';') >= 0;
    }

    /**
     * RFC 3986 percent-decoding. Malformed sequences are left as-is.
     * Encoded forward slash ({@code %2F}) is preserved because it carries
     * structural meaning as a path separator, decoding it conflates data
     * with path delimiters :-(.
     */
    private static String decodePercent(String path) {
        return decodePercent(path, true);
    }

    /**
     * RFC 3986 percent-decoding over the UTF-8 bytes of the path, so that already decoded
     * non-ASCII characters are copied as-is and never truncated to a single byte
     * (e.g. U+012E must not become {@code .}). Malformed sequences are left as-is.
     *
     * @param preserveEncodedSlash whether {@code %2F} should be kept encoded
     */
    private static String decodePercent(String path, boolean preserveEncodedSlash) {
        if (path.indexOf('%') < 0) {
            return path;
        }
        byte[] in = path.getBytes(StandardCharsets.UTF_8);
        byte[] buf = new byte[in.length];
        int pos = 0;
        int i = 0;
        boolean modified = false;
        while (i < in.length) {
            byte b = in[i];
            if (b == '%' && i + 2 < in.length) {
                int hi = hexDigit((char) in[i + 1]);
                int lo = hexDigit((char) in[i + 2]);
                if (hi >= 0 && lo >= 0) {
                    int val = (hi << 4) | lo;
                    if (val == '/' && preserveEncodedSlash) {
                        buf[pos++] = in[i];
                        buf[pos++] = in[i + 1];
                        buf[pos++] = in[i + 2];
                        i += 3;
                        continue;
                    }
                    buf[pos++] = (byte) val;
                    i += 3;
                    modified = true;
                    continue;
                }
            }
            buf[pos++] = b;
            i++;
        }
        return modified ? new String(buf, 0, pos, StandardCharsets.UTF_8) : path;
    }

    /**
     * Checks whether the request path is ambiguous, meaning that matrix parameter stripping or percent-decoding
     * (including double encoding and encoded slashes) produces a path that the security layer and the
     * downstream handlers may interpret differently. A path is ambiguous when, after any of these
     * transformations, it contains a {@code .} or {@code ..} segment, a backslash or a NUL character,
     * or when it combines an encoded slash ({@code %2F}) with matrix parameters.
     * <p>
     * Legitimate clients never send such paths: dot segments are resolved by clients and by
     * {@link RoutingContext#normalizedPath()} before this check.
     *
     * @param path the path from {@link RoutingContext#normalizedPath()}
     * @return true if the path is ambiguous and should be rejected
     */
    public static boolean isAmbiguousPath(String path) {
        if (path.indexOf('%') < 0 && path.indexOf(';') < 0 && path.indexOf('\\') < 0) {
            return false;
        }
        if (path.indexOf(';') >= 0 && containsEncodedSlash(path)) {
            // Quarkus REST decodes %2F in path segments when matrix parameters are present
            return true;
        }
        // strip matrix parameters, then decode
        if (hasUnsafeSegment(fullyDecode(pathWithoutMatrixParams(path), false))) {
            return true;
        }
        // decode, then strip matrix parameters (catches %3B)
        return hasUnsafeSegment(pathWithoutMatrixParams(fullyDecode(path, false)));
    }

    private static String fullyDecode(String path, boolean preserveEncodedSlash) {
        while (path.indexOf('%') >= 0) {
            String decoded = decodePercent(path, preserveEncodedSlash);
            if (decoded.equals(path)) {
                break;
            }
            path = decoded;
        }
        return path;
    }

    private static boolean hasUnsafeSegment(String path) {
        if (path.indexOf('\0') >= 0 || path.indexOf('\\') >= 0) {
            return true;
        }
        int start = 0;
        int len = path.length();
        while (start <= len) {
            int end = path.indexOf('/', start);
            if (end < 0) {
                end = len;
            }
            int segLen = end - start;
            if ((segLen == 1 && path.charAt(start) == '.')
                    || (segLen == 2 && path.charAt(start) == '.' && path.charAt(start + 1) == '.')) {
                return true;
            }
            start = end + 1;
        }
        return false;
    }

    private static int hexDigit(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        } else if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        } else if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        return -1;
    }

    /**
     * Checks whether the path contains a percent-encoded forward slash ({@code %2F} or {@code %2f}).
     */
    public static boolean containsEncodedSlash(String path) {
        int idx = path.indexOf('%');
        while (idx >= 0 && idx + 2 < path.length()) {
            if (path.charAt(idx + 1) == '2' && (path.charAt(idx + 2) == 'F' || path.charAt(idx + 2) == 'f')) {
                return true;
            }
            idx = path.indexOf('%', idx + 1);
        }
        return false;
    }

    /**
     * Provides all the {@link SecurityIdentity} created by the inclusive authentication.
     *
     * @return null if {@link RoutingContext} is not available or {@link #getSecurityIdentities(RoutingContext)}
     * @see #getSecurityIdentities(RoutingContext)
     */
    public static Map<String, SecurityIdentity> getSecurityIdentities(SecurityIdentity identity) {
        var routingContext = getRoutingContextAttribute(identity);
        if (routingContext == null) {
            return null;
        }
        return getSecurityIdentities(routingContext);
    }

    /**
     * When inclusive authentication is enabled, we allow all authentication mechanisms to produce identity.
     * However, only the first identity (provided by applicable mechanism with the highest priority) is stored
     * in the CDI container. Therefore, we put all the identities into the RoutingContext.
     *
     * @return null if no identities were found or map with authentication mechanism key and security identity value
     */
    public static Map<String, SecurityIdentity> getSecurityIdentities(RoutingContext routingContext) {
        return routingContext.get(SECURITY_IDENTITIES_ATTRIBUTE);
    }

    public static AuthenticationRequest setRoutingContextAttribute(AuthenticationRequest request, RoutingContext context) {
        request.setAttribute(ROUTING_CONTEXT_ATTRIBUTE, context);
        return request;
    }

    public static RoutingContext getRoutingContextAttribute(AuthenticationRequest request) {
        return request.getAttribute(ROUTING_CONTEXT_ATTRIBUTE);
    }

    public static RoutingContext getRoutingContextAttribute(SecurityIdentity identity) {
        RoutingContext routingContext = identity.getAttribute(RoutingContext.class.getName());
        if (routingContext != null) {
            return routingContext;
        }
        return identity.getAttribute(ROUTING_CONTEXT_ATTRIBUTE);
    }

    public static RoutingContext getRoutingContextAttribute(Map<String, Object> authenticationRequestAttributes) {
        return (RoutingContext) authenticationRequestAttributes.get(ROUTING_CONTEXT_ATTRIBUTE);
    }

    public static String getCommonName(X500Principal principal) {
        return getRdnValue(principal, COMMON_NAME);
    }

    static String getRdnValue(X500Principal principal, String rdnType) {
        try {
            LdapName ldapDN = new LdapName(principal.getName());

            // Apparently for some RDN variations it might not produce correct results
            // Can be tuned as necessary.
            for (Rdn rdn : ldapDN.getRdns()) {
                if (rdnType.equalsIgnoreCase(rdn.getType())) {
                    return rdn.getValue().toString();
                }
            }
        } catch (InvalidNameException ex) {
            // Failing the augmentation process because of this exception seems unnecessary
            // The RDN my include some characters unexpected by the legacy LdapName API specification.
        }
        return null;
    }

    /**
     * Adds {@link AuthenticationFailedException} failure to the current {@link RoutingContext}.
     * Main motivation is to have {@link AuthenticationFailedException#getAttributes()} available during challenge.
     */
    public static void addAuthenticationFailureToEvent(AuthenticationFailedException exception, RoutingContext routingContext) {
        if (routingContext != null && exception != null) {
            routingContext.put(AUTHENTICATION_FAILURE_KEY, exception);
        }
    }

    public static AuthenticationFailedException getAuthenticationFailureFromEvent(RoutingContext routingContext) {
        if (routingContext != null) {
            return routingContext.get(AUTHENTICATION_FAILURE_KEY);
        }
        return null;
    }

    /**
     * @return {@link AuthRuntimeConfig} with the default values, ignoring any user configuration.
     */
    public static AuthRuntimeConfig getDefaultAuthConfig() {
        // ConfigInstanceBuilder does not expand expressions in default values. The default of these properties is
        // an expression that resolves to empty when 'quarkus.http.auth.form.login-page-query-params' is not set.
        FormAuthConfig form = ConfigInstanceBuilder.forInterface(FormAuthConfig.class)
                .with(FormAuthConfig::errorPageQueryParams, Optional.<Set<String>> empty())
                .with(FormAuthConfig::landingPageQueryParams, Optional.<Set<String>> empty())
                .build();
        return ConfigInstanceBuilder.forInterface(AuthRuntimeConfig.class)
                .with(AuthRuntimeConfig::form, form)
                .build();
    }

    /**
     * @return {@link CORSConfig} with the default values, ignoring any user configuration.
     */
    public static CORSConfig getDefaultCorsConfig() {
        return ConfigInstanceBuilder.forInterface(CORSConfig.class).build();
    }
}
