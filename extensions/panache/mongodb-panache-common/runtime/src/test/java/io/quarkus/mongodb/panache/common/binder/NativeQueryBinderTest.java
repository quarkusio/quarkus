package io.quarkus.mongodb.panache.common.binder;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;

import org.bson.Document;
import org.junit.jupiter.api.Test;

public class NativeQueryBinderTest {

    @Test
    public void indexedParameters() {
        Document query = (Document) NativeQueryBinder.bindQuery("{'a': ?1, 'b': ?2}", new Object[] { "x", 2 });
        assertThat(query).containsEntry("a", "x").containsEntry("b", 2);
    }

    @Test
    public void tenthIndexedParameterIsNotTheFirstOne() {
        Object[] params = new Object[11];
        StringBuilder sb = new StringBuilder("{");
        for (int i = 1; i <= params.length; i++) {
            params[i - 1] = "value" + i;
            sb.append(i == 1 ? "" : ", ").append("'f").append(i).append("': ?").append(i);
        }
        sb.append("}");

        Document query = (Document) NativeQueryBinder.bindQuery(sb.toString(), params);

        for (int i = 1; i <= params.length; i++) {
            assertThat(query).containsEntry("f" + i, "value" + i);
        }
    }

    @Test
    public void namedParameterWhoseNameStartsWithAnotherName() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("id", 1);
        params.put("idList", "list");
        params.put("i", "short");

        Document query = (Document) NativeQueryBinder.bindQuery("{'a': :id, 'b': :idList, 'c': :i}", params);

        assertThat(query).containsEntry("a", 1).containsEntry("b", "list").containsEntry("c", "short");
    }
}
