package io.quarkus.redis.deployment.client;

import static io.quarkus.redis.deployment.client.RedisClientProcessor.configureAndCreateSyntheticBean;
import static io.quarkus.redis.deployment.client.RedisClientProcessorSupport.injectedClients;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;

import io.quarkus.arc.ActiveResult;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.arc.deployment.BeanDiscoveryFinishedBuildItem;
import io.quarkus.arc.deployment.SyntheticBeanBuildItem;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.ExecutionTime;
import io.quarkus.deployment.annotations.Record;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.redis.datasource.ReactiveRedisDataSource;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.datasource.codecs.Codec;
import io.quarkus.redis.deployment.spi.RedisClientDefinedBuildItem;
import io.quarkus.redis.deployment.spi.RedisClientRequestBuildItem;
import io.quarkus.redis.runtime.client.RedisClientConnection;
import io.quarkus.redis.runtime.client.RedisClientRecorder;
import io.quarkus.redis.runtime.client.config.RedisConfig;
import io.quarkus.redis.runtime.datasource.BlockingRedisDataSourceImpl;
import io.quarkus.redis.runtime.datasource.ReactiveRedisDataSourceImpl;
import io.vertx.core.Vertx;

public class RedisDatasourceProcessor {

    private static final List<DotName> SUPPORTED_INJECTION_TYPE = List.of(
            DotName.createSimple(RedisDataSource.class.getName()),
            DotName.createSimple(ReactiveRedisDataSource.class.getName()));

    /**
     * Requests the Redis clients of the data sources that the application injects.
     */
    @BuildStep
    public void detectUsage(
            BuildProducer<RedisClientRequestBuildItem> request,
            RedisBuildTimeConfig buildTimeConfig,
            BeanDiscoveryFinishedBuildItem beans) {
        injectedClients(beans, SUPPORTED_INJECTION_TYPE, buildTimeConfig,
                (name, reason) -> request.produce(new RedisClientRequestBuildItem(name, reason)));
    }

    @BuildStep
    public void makeCodecsUnremovable(CombinedIndexBuildItem index, BuildProducer<AdditionalBeanBuildItem> producer) {
        producer.produce(AdditionalBeanBuildItem.unremovableOf(Codec.class));

        for (ClassInfo implementor : index.getIndex().getAllKnownImplementors(Codec.class.getName())) {
            producer.produce(AdditionalBeanBuildItem.unremovableOf(implementor.name().toString()));
        }
    }

    @BuildStep
    @Record(ExecutionTime.RUNTIME_INIT)
    public void init(RedisClientRecorder recorder,
            ServiceRegistrar reg,
            List<RedisClientDefinedBuildItem> clients,
            BuildProducer<SyntheticBeanBuildItem> syntheticBeans) {

        Set<String> names = new LinkedHashSet<>();
        for (RedisClientDefinedBuildItem client : clients) {
            names.add(client.getName());
        }

        // Register codecs from CDI before any data source is created
        reg.forService("io.quarkus.redis.codecs")
                .atPhase(io.quarkus.core.Phase.DATA)
                .require(io.quarkus.arc.runtime.BeanContainer.class)
                .onStart((ctx, bc) -> {
                    io.quarkus.redis.datasource.codecs.Codecs.register(
                            jakarta.enterprise.inject.spi.CDI.current()
                                    .select(io.quarkus.redis.datasource.codecs.Codec.class).stream());
                });

        for (String name : names) {
            Supplier<ActiveResult> checkActive = recorder.checkActive(name);

            // Reactive data source service
            reg.forService(ReactiveRedisDataSource.class, name)
                    .atPhase(io.quarkus.core.Phase.DATA)
                    .after("io.quarkus.redis.codecs")
                    .request(RedisClientConnection.class, name)
                    .require(Vertx.class)
                    .require(RedisConfig.class)
                    .optional()
                    .onStart((ctx, connOpt, vertx, config) -> connOpt.map(conn -> new ReactiveRedisDataSourceImpl(
                            io.vertx.mutiny.core.Vertx.newInstance(vertx),
                            conn.redis(), conn.api(), config.clients().get(name).subscribeTimeout())));

            // Blocking data source service
            reg.forService(RedisDataSource.class, name)
                    .atPhase(io.quarkus.core.Phase.DATA)
                    .request(ReactiveRedisDataSource.class, name)
                    .require(RedisConfig.class)
                    .optional()
                    .onStart((ctx, dsOpt, config) -> dsOpt.map(ds -> {
                        java.time.Duration timeout = config.clients().get(name).timeout();
                        return new BlockingRedisDataSourceImpl((ReactiveRedisDataSourceImpl) ds, timeout);
                    }));

            // Synthetic beans
            syntheticBeans.produce(configureAndCreateSyntheticBean(name, ReactiveRedisDataSource.class, checkActive));
            syntheticBeans.produce(configureAndCreateSyntheticBean(name, RedisDataSource.class, checkActive));
        }
    }
}
