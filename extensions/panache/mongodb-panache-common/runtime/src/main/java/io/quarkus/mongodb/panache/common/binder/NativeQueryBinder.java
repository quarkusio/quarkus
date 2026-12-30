package io.quarkus.mongodb.panache.common.binder;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.bson.Document;
import org.bson.conversions.Bson;

public class NativeQueryBinder {

    private static final String PLACEHOLDER_PREFIX = "__PANACHE_PARAM_";
    private static final String PLACEHOLDER_SUFFIX = "__";

    public static Bson bindQuery(String query, Object[] params) {
        Map<String, Object> placeholderValues = new HashMap<>();
        for (int i = 1; i <= params.length; i++) {
            placeholderValues.put(toPlaceholder("?" + i), CommonQueryBinder.paramValue(params[i - 1]));
        }
        // The query is read once and the whole number after a question mark is the index of the parameter:
        // replacing ?1, then ?2 and so on in the text would also replace ?1 inside ?10.
        StringBuilder bound = new StringBuilder(query.length() + 16 * params.length);
        int pos = 0;
        while (pos < query.length()) {
            char c = query.charAt(pos);
            if (c == '?') {
                int end = pos + 1;
                while (end < query.length() && query.charAt(end) >= '0' && query.charAt(end) <= '9') {
                    end++;
                }
                String placeholder = toPlaceholder(query.substring(pos, end));
                if (end > pos + 1 && placeholderValues.containsKey(placeholder)) {
                    bound.append('\'').append(placeholder).append('\'');
                    pos = end;
                    continue;
                }
            }
            bound.append(c);
            pos++;
        }
        String boundQuery = bound.toString();

        Document document = Document.parse(boundQuery);
        replacePlaceholders(document, placeholderValues);
        return document;
    }

    public static Bson bindQuery(String query, Map<String, Object> params) {
        Map<String, Object> placeholderValues = new HashMap<>();
        // the longest names first: at a colon, :idList must be tried before :id
        List<String> names = new ArrayList<>(params.keySet());
        names.sort(new Comparator<String>() {
            @Override
            public int compare(String name1, String name2) {
                return Integer.compare(name2.length(), name1.length());
            }
        });
        for (String name : names) {
            placeholderValues.put(toPlaceholder(":" + name), CommonQueryBinder.paramValue(params.get(name)));
        }
        // The query is read once: replacing each name in the text, one after the other, would also replace
        // a name inside a longer name and inside the placeholders already written.
        StringBuilder bound = new StringBuilder(query.length() + 16 * names.size());
        int pos = 0;
        while (pos < query.length()) {
            char c = query.charAt(pos);
            if (c == ':') {
                String matched = null;
                for (String name : names) {
                    if (!name.isEmpty() && query.startsWith(name, pos + 1)) {
                        matched = name;
                        break;
                    }
                }
                if (matched != null) {
                    bound.append('\'').append(toPlaceholder(":" + matched)).append('\'');
                    pos += 1 + matched.length();
                    continue;
                }
            }
            bound.append(c);
            pos++;
        }
        String boundQuery = bound.toString();

        Document document = Document.parse(boundQuery);
        replacePlaceholders(document, placeholderValues);
        return document;
    }

    private static String toPlaceholder(String key) {
        return PLACEHOLDER_PREFIX + key + PLACEHOLDER_SUFFIX;
    }

    @SuppressWarnings("unchecked")
    private static void replacePlaceholders(Document document, Map<String, Object> placeholderValues) {
        for (Map.Entry<String, Object> entry : document.entrySet()) {
            Object value = entry.getValue();
            if (value instanceof String && placeholderValues.containsKey(value)) {
                document.put(entry.getKey(), placeholderValues.get(value));
            } else if (value instanceof Document) {
                replacePlaceholders((Document) value, placeholderValues);
            } else if (value instanceof List) {
                replaceInList((List<Object>) value, placeholderValues);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void replaceInList(List<Object> list, Map<String, Object> placeholderValues) {
        for (int i = 0; i < list.size(); i++) {
            Object item = list.get(i);
            if (item instanceof String && placeholderValues.containsKey(item)) {
                list.set(i, placeholderValues.get(item));
            } else if (item instanceof Document) {
                replacePlaceholders((Document) item, placeholderValues);
            } else if (item instanceof List) {
                replaceInList((List<Object>) item, placeholderValues);
            }
        }
    }
}
