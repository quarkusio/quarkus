package io.quarkus.vertx.http.testrunner.profiles;

import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class AlphaService {

    public String name() {
        return "alpha";
    }
}
