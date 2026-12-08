package io.quarkus.vertx.http.runtime.attribute;

import java.util.ArrayDeque;
import java.util.List;

import io.quarkus.vertx.http.runtime.filters.OriginalRequestContext;
import io.vertx.ext.web.RoutingContext;

/**
 * Query parameter
 */
public class QueryParameterAttribute implements ExchangeAttribute {

    private final String parameter;
    private final boolean useOriginalRequest;

    public QueryParameterAttribute(String parameter, boolean useOriginalRequest) {
        this.parameter = parameter;
        this.useOriginalRequest = useOriginalRequest;
    }

    @Override
    public String readAttribute(final RoutingContext exchange) {
        List<String> res = useOriginalRequest ? OriginalRequestContext.getAllQueryParams(exchange, parameter)
                : exchange.queryParams().getAll(parameter);
        if (res == null) {
            return null;
        } else if (res.isEmpty()) {
            return "";
        } else if (res.size() == 1) {
            return escapeControlCharacters(res.get(0));
        } else {
            StringBuilder sb = new StringBuilder("[");
            int i = 0;
            for (String s : res) {
                sb.append(escapeControlCharacters(s));
                if (++i != res.size()) {
                    sb.append(", ");
                }
            }
            sb.append("]");
            return sb.toString();
        }
    }

    @Override
    public void writeAttribute(final RoutingContext exchange, final String newValue) throws ReadOnlyAttributeException {
        final ArrayDeque<String> value = new ArrayDeque<>();
        value.add(newValue);
        exchange.queryParams().set(parameter, value);
    }

    public static final class Builder implements ExchangeAttributeBuilder {

        @Override
        public String name() {
            return "Query Parameter";
        }

        @Override
        public ExchangeAttribute build(final String token) {
            if (token.startsWith("%{q,") && token.endsWith("}")) {
                final String qp = token.substring(4, token.length() - 1);
                return new QueryParameterAttribute(qp, false);
            }
            if (token.startsWith("%{<q,") && token.endsWith("}")) {
                final String qp = token.substring(5, token.length() - 1);
                return new QueryParameterAttribute(qp, true);
            }
            return null;
        }

        @Override
        public int priority() {
            return 0;
        }
    }

    /**
     * The values of the query parameters are decoded, so they may contain line breaks or other control characters,
     * which would let a client add lines to the access log. The backslash is escaped as well, so that a backslash sent
     * by the client cannot be taken for an escaped character.
     */
    private static String escapeControlCharacters(String value) {
        StringBuilder escaped = null;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            // C0 control characters, DEL and the line separators of Unicode (NEL, LS and PS)
            if (c < 0x20 || c == 0x7f || c == '\\' || c == 0x85 || c == 0x2028 || c == 0x2029) {
                if (escaped == null) {
                    escaped = new StringBuilder(value.length() + 8).append(value, 0, i);
                }
                switch (c) {
                    case '\n' -> escaped.append("\\n");
                    case '\r' -> escaped.append("\\r");
                    case '\t' -> escaped.append("\\t");
                    case '\\' -> escaped.append("\\\\");
                    default -> {
                        if (c < 0x80) {
                            escaped.append(String.format("\\x%02x", (int) c));
                        } else {
                            escaped.append(String.format("\\u%04x", (int) c));
                        }
                    }
                }
            } else if (escaped != null) {
                escaped.append(c);
            }
        }
        return escaped == null ? value : escaped.toString();
    }
}
