package io.quarkus.redis.runtime.datasource;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;

import org.junit.jupiter.api.Test;

import io.quarkus.redis.datasource.keys.RedisValueType;
import io.vertx.redis.client.impl.types.SimpleStringType;

class DecodeRedisTypeTest {

    @Test
    void decodesTypeRepliesInTurkishLocale() {
        Locale previous = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        try {
            AbstractKeyCommands<String> keys = new AbstractKeyCommands<>(null, String.class);
            assertThat(keys.decodeRedisType(SimpleStringType.create("string"))).isEqualTo(RedisValueType.STRING);
            assertThat(keys.decodeRedisType(SimpleStringType.create("list"))).isEqualTo(RedisValueType.LIST);
        } finally {
            Locale.setDefault(previous);
        }
    }
}
