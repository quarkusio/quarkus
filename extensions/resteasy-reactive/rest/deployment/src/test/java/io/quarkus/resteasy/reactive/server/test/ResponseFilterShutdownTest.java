package io.quarkus.resteasy.reactive.server.test;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.ext.Provider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.runtime.QuarkusApplication;
import io.quarkus.runtime.annotations.QuarkusMain;
import io.quarkus.test.QuarkusProdModeTest;

// Quarkus REST must close its CDI-backed filter handles while the ArC container is still running.
class ResponseFilterShutdownTest {
    @RegisterExtension
    static final QuarkusProdModeTest APP = new QuarkusProdModeTest()
            .withApplicationRoot(jar -> jar.addClasses(Main.class, Resource.class, ResponseFilter.class))
            .setRun(true)
            .setExpectExit(true);

    @Test
    void closesFilterBeforeArcShutsDown() {
        assertThat(APP.getExitCode()).isZero();
        // A failed shutdown task is logged without changing the exit code. With setExpectExit(true),
        // the harness captures output through process exit, including shutdown.
        assertThat(APP.getStartupConsoleOutput())
                .contains("stopped in")
                .doesNotContain("Running a shutdown task failed", "ArC container not initialized");
    }

    @QuarkusMain
    public static class Main implements QuarkusApplication {
        @Override
        public int run(String... args) {
            // REST creates the filter handle at startup, so no HTTP request is needed.
            // Returning from the command-mode entry point triggers normal shutdown.
            return 0;
        }
    }

    @Path("/hello")
    public static class Resource {
        @GET
        public String hello() {
            return "hello";
        }
    }

    // The CDI scope ensures REST uses an ArC instance handle for this provider.
    @ApplicationScoped
    @Provider
    public static class ResponseFilter implements ContainerResponseFilter {
        @Override
        public void filter(ContainerRequestContext request, ContainerResponseContext response) {
            response.getHeaders().add("X-Filtered", "true");
        }
    }
}
