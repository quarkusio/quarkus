package io.quarkus.redis.runtime.datasource;

import java.time.Duration;

import io.quarkus.redis.datasource.geo.GeoAddArgs;
import io.quarkus.redis.datasource.geo.GeoItem;
import io.quarkus.redis.datasource.geo.GeoPosition;
import io.quarkus.redis.datasource.geo.GeoSearchArgs;
import io.quarkus.redis.datasource.geo.GeoSearchStoreArgs;
import io.quarkus.redis.datasource.geo.GeoUnit;
import io.quarkus.redis.datasource.geo.ReactiveTransactionalGeoCommands;
import io.quarkus.redis.datasource.geo.TransactionalGeoCommands;
import io.quarkus.redis.datasource.transactions.TransactionalRedisDataSource;

public class BlockingTransactionalGeoCommandsImpl<K, V> extends AbstractTransactionalRedisCommandGroup
        implements TransactionalGeoCommands<K, V> {

    private final ReactiveTransactionalGeoCommands<K, V> reactive;

    public BlockingTransactionalGeoCommandsImpl(TransactionalRedisDataSource ds,
            ReactiveTransactionalGeoCommands<K, V> reactive, Duration timeout) {
        super(ds, timeout);
        this.reactive = reactive;
    }

    @Override
    public void geoadd(K key, double longitude, double latitude, V member) {
        this.reactive.geoadd(key, longitude, latitude, member).await().atMost(this.timeout);
    }

    @Override
    public void geoadd(K key, GeoPosition position, V member) {
        this.reactive.geoadd(key, position, member).await().atMost(this.timeout);
    }

    @Override
    public void geoadd(K key, GeoItem<V> item) {
        this.reactive.geoadd(key, item).await().atMost(this.timeout);
    }

    @Override
    public void geoadd(K key, GeoItem<V>... items) {
        this.reactive.geoadd(key, items).await().atMost(this.timeout);
    }

    @Override
    public void geoadd(K key, double longitude, double latitude, V member, GeoAddArgs args) {
        this.reactive.geoadd(key, longitude, latitude, member, args).await().atMost(this.timeout);
    }

    @Override
    public void geoadd(K key, GeoItem<V> item, GeoAddArgs args) {
        this.reactive.geoadd(key, item, args).await().atMost(this.timeout);
    }

    @Override
    public void geoadd(K key, GeoAddArgs args, GeoItem<V>... items) {
        this.reactive.geoadd(key, args, items).await().atMost(this.timeout);
    }

    @Override
    public void geodist(K key, V from, V to, GeoUnit unit) {
        this.reactive.geodist(key, from, to, unit).await().atMost(this.timeout);
    }

    @Override
    public void geohash(K key, V... members) {
        this.reactive.geohash(key, members).await().atMost(this.timeout);
    }

    @Override
    public void geopos(K key, V... members) {
        this.reactive.geopos(key, members).await().atMost(this.timeout);
    }

    @Override
    public void geosearch(K key, GeoSearchArgs<V> args) {
        this.reactive.geosearch(key, args).await().atMost(this.timeout);
    }

    @Override
    public void geosearchstore(K destination, K key, GeoSearchStoreArgs<V> args, boolean storeDist) {
        this.reactive.geosearchstore(destination, key, args, storeDist).await().atMost(this.timeout);
    }
}
