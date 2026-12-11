package io.quarkus.netty.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.SingleThreadIoEventLoop;
import io.netty.channel.nio.NioIoHandler;
import io.netty.util.concurrent.EventExecutor;
import io.quarkus.test.QuarkusExtensionTest;

class NettyEventLoopIoRatioTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .withEmptyApplication();

    @Test
    void eventLoopsDefaultToIoRatio50() {
        MultiThreadIoEventLoopGroup group = new MultiThreadIoEventLoopGroup(2, NioIoHandler.newFactory());
        try {
            assertThat(group).hasSize(2);
            for (EventExecutor executor : group) {
                assertThat(executor).isInstanceOf(SingleThreadIoEventLoop.class);
                assertThat(((SingleThreadIoEventLoop) executor).getIoRatio()).isEqualTo(50);
            }
        } finally {
            group.shutdownGracefully(0, 10, TimeUnit.SECONDS).syncUninterruptibly();
        }
    }
}
