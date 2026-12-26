package io.quarkus.vertx.http.runtime.attribute;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.stream.Collectors;

import io.quarkus.vertx.http.runtime.AccessLogConfig;
import io.quarkus.vertx.http.runtime.VertxHttpConfig;
import io.smallrye.config.Config;
import io.vertx.core.MultiMap;
import io.vertx.core.http.HttpHeaders;
import io.vertx.ext.web.RoutingContext;

public class AllRequestHeadersAttribute implements ExchangeAttribute {

    private static final String AUTHORIZATION_HEADER = String.valueOf(HttpHeaders.AUTHORIZATION).toLowerCase(Locale.ROOT);
    private static final String COOKIE_HEADER = String.valueOf(HttpHeaders.COOKIE).toLowerCase(Locale.ROOT);
    private static final String MASKED_VALUE = "<hidden>";

    private final Set<String> maskedHeaders;
    private final Set<String> maskedCookies;

    AllRequestHeadersAttribute() {
        this(Set.of(), Set.of());
    }

    AllRequestHeadersAttribute(AccessLogConfig config) {
        this(config.maskedHeaders().orElse(Set.of()), config.maskedCookies().orElse(Set.of()));
    }

    AllRequestHeadersAttribute(Set<String> maskedHeaders, Set<String> maskedCookies) {
        this.maskedHeaders = toLowerCaseStringSet(maskedHeaders);
        this.maskedCookies = toLowerCaseStringSet(maskedCookies);
    }

    private static Set<String> toLowerCaseStringSet(Set<String> set) {
        return set.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
    }

    @Override
    public String readAttribute(RoutingContext exchange) {
        return readAttribute(exchange.request().headers());
    }

    String readAttribute(MultiMap headers) {
        if (headers.isEmpty()) {
            return null;
        } else {
            final StringJoiner joiner = new StringJoiner(System.lineSeparator());

            for (Map.Entry<String, String> header : headers) {
                joiner.add(header.getKey() + ": " + maskHeaderValue(header.getKey(), header.getValue()));
            }

            return joiner.toString();
        }
    }

    String maskHeaderValue(String headerName, String headerValue) {
        if (headerValue == null) {
            return null;
        }

        String headerNameLowerCase = headerName.toLowerCase(Locale.ROOT);

        if (AUTHORIZATION_HEADER.equals(headerNameLowerCase)) {
            return maskAuthorizationHeaderValue(headerValue);
        }

        if (COOKIE_HEADER.equals(headerNameLowerCase)) {
            return maskCookieHeaderValue(headerValue);
        }

        if (maskedHeaders.contains(headerNameLowerCase)) {
            return MASKED_VALUE;
        }

        return headerValue;
    }

    private String maskAuthorizationHeaderValue(String headerValue) {
        int idx = headerValue.indexOf(' ');
        final String scheme = idx > 0 ? headerValue.substring(0, idx) : null;

        if (scheme != null) {
            return scheme + " " + MASKED_VALUE;
        } else {
            return MASKED_VALUE;
        }
    }

    private String maskCookieHeaderValue(String headerValue) {
        if (maskedCookies.isEmpty()) {
            return headerValue;
        }

        final StringJoiner joiner = new StringJoiner("; ");
        for (String pair : headerValue.split(";")) {
            String trimmed = pair.trim();
            int idx = trimmed.indexOf('=');
            String cookieName = idx > 0 ? trimmed.substring(0, idx).trim() : null;

            if (cookieName != null && maskedCookies.contains(cookieName.toLowerCase(Locale.ROOT))) {
                joiner.add(cookieName + "=" + MASKED_VALUE);
            } else {
                joiner.add(trimmed);
            }
        }

        return joiner.toString();
    }

    @Override
    public void writeAttribute(RoutingContext exchange, String newValue) throws ReadOnlyAttributeException {
        throw new ReadOnlyAttributeException("Headers", newValue);
    }

    public static final class Builder implements ExchangeAttributeBuilder {

        @Override
        public String name() {
            return "Headers";
        }

        @Override
        public ExchangeAttribute build(final String token) {
            if (token.equals("%{ALL_REQUEST_HEADERS}")) {
                return new AllRequestHeadersAttribute(getConfigMapping());
            }
            return null;
        }

        @Override
        public int priority() {
            return 0;
        }

        private static AccessLogConfig getConfigMapping() {
            return Config.get().getConfigMapping(VertxHttpConfig.class).accessLog();
        }

    }

}
