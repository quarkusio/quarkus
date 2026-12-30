package io.quarkus.vertx.http.testrunner.intercepted;

import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class GuardedService {

    @Guarded
    public String call() {
        return "called";
    }
}
