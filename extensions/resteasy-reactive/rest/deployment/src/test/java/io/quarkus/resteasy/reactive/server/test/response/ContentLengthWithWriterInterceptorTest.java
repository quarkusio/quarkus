package io.quarkus.resteasy.reactive.server.test.response;

import static io.restassured.RestAssured.when;
import static org.hamcrest.CoreMatchers.equalTo;
import static org.hamcrest.CoreMatchers.nullValue;

import java.io.IOException;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.annotation.Priority;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NameBinding;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;
import jakarta.ws.rs.ext.WriterInterceptor;
import jakarta.ws.rs.ext.WriterInterceptorContext;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

public class ContentLengthWithWriterInterceptorTest {

    private static final String LARGE_BODY = "a".repeat(1000);

    @RegisterExtension
    static QuarkusExtensionTest runner = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(DownloadResource.class, NoOpWriterInterceptor.class)
                    .addAsResource(new StringAsset("quarkus.rest.output-buffer-size = 256"),
                            "application.properties"));

    @Test
    void interceptedResponseHasOnlyContentLength() {
        when()
                .get("/download/intercepted")
                .then().statusCode(200)
                .body(equalTo(LARGE_BODY))
                .header("Content-Length", String.valueOf(LARGE_BODY.length()))
                .header("Transfer-Encoding", nullValue());
    }

    @Test
    void plainResponseHasOnlyContentLength() {
        when()
                .get("/download/plain")
                .then().statusCode(200)
                .body(equalTo(LARGE_BODY))
                .header("Content-Length", String.valueOf(LARGE_BODY.length()))
                .header("Transfer-Encoding", nullValue());
    }

    @NameBinding
    @Retention(RetentionPolicy.RUNTIME)
    @Target({ ElementType.TYPE, ElementType.METHOD })
    public @interface Intercepted {
    }

    @Path("download")
    public static final class DownloadResource {

        @GET
        @Path("intercepted")
        @Intercepted
        public Response intercepted() {
            return responseWithContentLength();
        }

        @GET
        @Path("plain")
        public Response plain() {
            return responseWithContentLength();
        }

        private Response responseWithContentLength() {
            return Response.ok(LARGE_BODY)
                    .header("Content-Length", String.valueOf(LARGE_BODY.length()))
                    .build();
        }
    }

    @Provider
    @Priority(Priorities.USER)
    public static final class NoOpWriterInterceptor implements WriterInterceptor {

        static final AtomicInteger INVOCATIONS = new AtomicInteger();

        @Override
        public void aroundWriteTo(WriterInterceptorContext context) throws IOException, WebApplicationException {
            INVOCATIONS.incrementAndGet();
            context.proceed();
        }
    }
}
