package io.quarkus.deployment.builditem;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.quarkus.bootstrap.classloading.QuarkusClassLoader;

class CuratedApplicationShutdownBuildItemTest {

    @Test
    void firstRunOnlyTaskIsNotAddedAgainOnLiveReload() {
        List<String> ran = new ArrayList<>();
        try (QuarkusClassLoader baseCl = createBaseClassLoader()) {
            // Each augmentation gets its own build item, only the first one is a first run
            new CuratedApplicationShutdownBuildItem(baseCl, true).addCloseTask(() -> ran.add("start"), true);
            new CuratedApplicationShutdownBuildItem(baseCl, false).addCloseTask(() -> ran.add("reload 1"), true);
            new CuratedApplicationShutdownBuildItem(baseCl, false).addCloseTask(() -> ran.add("reload 2"), true);
        }
        assertThat(ran).containsExactly("start");
    }

    @Test
    void taskIsAddedOnEveryRunWhenNotFirstRunOnly() {
        List<String> ran = new ArrayList<>();
        try (QuarkusClassLoader baseCl = createBaseClassLoader()) {
            new CuratedApplicationShutdownBuildItem(baseCl, true).addCloseTask(() -> ran.add("start"), false);
            new CuratedApplicationShutdownBuildItem(baseCl, false).addCloseTask(() -> ran.add("reload 1"), false);
            new CuratedApplicationShutdownBuildItem(baseCl, false).addCloseTask(() -> ran.add("reload 2"), false);
        }
        assertThat(ran).containsExactly("start", "reload 1", "reload 2");
    }

    private static QuarkusClassLoader createBaseClassLoader() {
        return QuarkusClassLoader.builder("curated-application-shutdown-test",
                CuratedApplicationShutdownBuildItemTest.class.getClassLoader(), true).build();
    }
}
