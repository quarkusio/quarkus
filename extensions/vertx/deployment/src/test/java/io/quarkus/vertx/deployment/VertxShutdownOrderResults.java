package io.quarkus.vertx.deployment;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class VertxShutdownOrderResults {

    public static final List<String> OBSERVATIONS = new CopyOnWriteArrayList<>();
}
