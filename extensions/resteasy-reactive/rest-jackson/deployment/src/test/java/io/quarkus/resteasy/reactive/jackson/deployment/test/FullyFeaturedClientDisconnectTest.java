package io.quarkus.resteasy.reactive.jackson.deployment.test;

import java.io.IOException;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.NameBinding;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.ext.Provider;
import jakarta.ws.rs.ext.WriterInterceptor;
import jakarta.ws.rs.ext.WriterInterceptorContext;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.fasterxml.jackson.annotation.JsonView;

import io.quarkus.test.QuarkusExtensionTest;
import io.vertx.core.http.HttpServerResponse;

/**
 * The use of {@link JsonView} activates the fully featured message body writer.
 */
public class FullyFeaturedClientDisconnectTest extends AbstractClientDisconnectTest {

    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(AbstractClientDisconnectTest.class, Resource.class, Views.class,
                    InterceptedResource.class, PayloadWithView.class, Intercepted.class, NoopWriterInterceptor.class))
            .overrideRuntimeConfigKey("quarkus.log.category.\"io.quarkus.vertx.http.runtime.QuarkusErrorHandler\".level",
                    "DEBUG");

    @Test
    void interceptedResponse() throws Exception {
        disconnectWhileWriting("/disconnect/intercepted");
        assertDisconnectLoggedAtDebug();
    }

    @Path("disconnect/intercepted")
    public static class InterceptedResource {

        @GET
        @Intercepted
        @JsonView(Views.Public.class)
        public PayloadWithView intercepted(@Context HttpServerResponse response) {
            return new PayloadWithView(response, 1);
        }
    }

    public static class PayloadWithView extends Payload {

        public PayloadWithView(HttpServerResponse response, int size) {
            super(response, size);
        }

        @Override
        @JsonView(Views.Public.class)
        public List<String> getValues() {
            return super.getValues();
        }
    }

    @NameBinding
    @Retention(RetentionPolicy.RUNTIME)
    public @interface Intercepted {
    }

    @Provider
    @Intercepted
    public static class NoopWriterInterceptor implements WriterInterceptor {

        @Override
        public void aroundWriteTo(WriterInterceptorContext context) throws IOException {
            context.proceed();
        }
    }
}
