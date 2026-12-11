package io.quarkus.test.opentelemetry;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.api.common.KeyValue;
import io.opentelemetry.api.common.Value;
import io.opentelemetry.api.common.ValueType;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

/**
 * How attributes travel between the application under test and the test: as a list of entries that keep the type of
 * each attribute, so that the test side rebuilds the very same {@link Attributes}.
 * Doubles travel as text to preserve NaN and infinities, including inside arrays and nested values.
 */
final class AttributesWireFormat {

    private AttributesWireFormat() {
    }

    static JsonArray encode(Attributes attributes) {
        JsonArray result = new JsonArray();
        for (Map.Entry<AttributeKey<?>, Object> entry : attributes.asMap().entrySet()) {
            AttributeKey<?> key = entry.getKey();
            JsonObject attribute = new JsonObject().put("key", key.getKey());
            switch (key.getType()) {
                case STRING, BOOLEAN, LONG -> attribute.put("type", key.getType().name()).put("value",
                        entry.getValue());
                case DOUBLE -> attribute.put("type", "DOUBLE").put("value", entry.getValue().toString());
                case STRING_ARRAY, BOOLEAN_ARRAY, LONG_ARRAY -> attribute.put("type", key.getType().name())
                        .put("value", new JsonArray((List<?>) entry.getValue()));
                case DOUBLE_ARRAY -> {
                    JsonArray values = new JsonArray();
                    for (Object value : (List<?>) entry.getValue()) {
                        values.add(value == null ? null : value.toString());
                    }
                    attribute.put("type", "DOUBLE_ARRAY").put("value", values);
                }
                case VALUE -> attribute.put("type", "VALUE").put("value", encodeValue((Value<?>) entry.getValue()));
            }
            result.add(attribute);
        }
        return result;
    }

    private static JsonObject encodeValue(Value<?> value) {
        JsonObject json = new JsonObject().put("type", value.getType().name());
        Object data = value.getValue();
        switch (value.getType()) {
            case STRING, LONG, BOOLEAN -> json.put("value", data);
            case DOUBLE -> json.put("value", data.toString());
            case BYTES -> {
                ByteBuffer buffer = ((ByteBuffer) data).duplicate();
                byte[] bytes = new byte[buffer.remaining()];
                buffer.get(bytes);
                json.put("value", bytes);
            }
            case ARRAY -> {
                JsonArray elements = new JsonArray();
                for (Object element : (List<?>) data) {
                    elements.add(encodeValue((Value<?>) element));
                }
                json.put("value", elements);
            }
            case KEY_VALUE_LIST -> {
                JsonArray entries = new JsonArray();
                for (Object element : (List<?>) data) {
                    KeyValue entry = (KeyValue) element;
                    entries.add(new JsonObject().put("key", entry.getKey()).put("value", encodeValue(entry.getValue())));
                }
                json.put("value", entries);
            }
            case EMPTY -> {
            }
        }
        return json;
    }

    private static Value<?> decodeValue(JsonObject json) {
        return switch (ValueType.valueOf(json.getString("type"))) {
            case STRING -> Value.of(json.getString("value"));
            case LONG -> Value.of(json.getLong("value"));
            case DOUBLE -> Value.of(Double.parseDouble(json.getString("value")));
            case BOOLEAN -> Value.of(json.getBoolean("value"));
            case BYTES -> Value.of(json.getBinary("value"));
            case EMPTY -> Value.empty();
            case ARRAY -> {
                JsonArray array = json.getJsonArray("value");
                List<Value<?>> elements = new ArrayList<>(array.size());
                for (int i = 0; i < array.size(); i++) {
                    elements.add(decodeValue(array.getJsonObject(i)));
                }
                yield Value.of(elements);
            }
            case KEY_VALUE_LIST -> {
                JsonArray array = json.getJsonArray("value");
                KeyValue[] entries = new KeyValue[array.size()];
                for (int i = 0; i < entries.length; i++) {
                    JsonObject entry = array.getJsonObject(i);
                    entries[i] = KeyValue.of(entry.getString("key"), decodeValue(entry.getJsonObject("value")));
                }
                yield Value.of(entries);
            }
        };
    }

    static Attributes decodeAttributes(JsonArray attributes) {
        AttributesBuilder builder = Attributes.builder();
        for (int i = 0; i < attributes.size(); i++) {
            JsonObject attribute = attributes.getJsonObject(i);
            String key = attribute.getString("key");
            String type = attribute.getString("type");
            switch (type) {
                case "STRING" -> builder.put(AttributeKey.stringKey(key), attribute.getString("value"));
                case "VALUE" -> builder.put(AttributeKey.valueKey(key), decodeValue(attribute.getJsonObject("value")));
                case "BOOLEAN" -> builder.put(AttributeKey.booleanKey(key), attribute.getBoolean("value"));
                case "LONG" -> builder.put(AttributeKey.longKey(key), attribute.getLong("value"));
                case "DOUBLE" -> builder.put(AttributeKey.doubleKey(key), Double.parseDouble(attribute.getString("value")));
                case "STRING_ARRAY" -> {
                    JsonArray values = attribute.getJsonArray("value");
                    List<String> list = new ArrayList<>(values.size());
                    for (int j = 0; j < values.size(); j++) {
                        list.add(values.getString(j));
                    }
                    builder.put(AttributeKey.stringArrayKey(key), list);
                }
                case "BOOLEAN_ARRAY" -> {
                    JsonArray values = attribute.getJsonArray("value");
                    List<Boolean> list = new ArrayList<>(values.size());
                    for (int j = 0; j < values.size(); j++) {
                        list.add(values.getBoolean(j));
                    }
                    builder.put(AttributeKey.booleanArrayKey(key), list);
                }
                case "LONG_ARRAY" -> {
                    JsonArray values = attribute.getJsonArray("value");
                    List<Long> list = new ArrayList<>(values.size());
                    for (int j = 0; j < values.size(); j++) {
                        list.add(values.getLong(j));
                    }
                    builder.put(AttributeKey.longArrayKey(key), list);
                }
                case "DOUBLE_ARRAY" -> {
                    JsonArray values = attribute.getJsonArray("value");
                    List<Double> list = new ArrayList<>(values.size());
                    for (int j = 0; j < values.size(); j++) {
                        String value = values.getString(j);
                        list.add(value == null ? null : Double.valueOf(value));
                    }
                    builder.put(AttributeKey.doubleArrayKey(key), list);
                }
                default -> throw new IllegalArgumentException("Unknown attribute type: " + type);
            }
        }
        return builder.build();
    }
}
