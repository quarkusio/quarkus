package io.quarkus.vertx.http.testrunner.profiles;

import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class BetaService {

    public String name() {
        return "beta";
    }
}
