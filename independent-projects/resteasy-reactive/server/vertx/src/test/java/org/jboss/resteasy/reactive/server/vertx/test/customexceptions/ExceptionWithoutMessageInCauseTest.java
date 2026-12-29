package org.jboss.resteasy.reactive.server.vertx.test.customexceptions;

import static org.jboss.resteasy.reactive.server.vertx.test.ExceptionUtil.removeStackTrace;

import java.util.List;
import java.util.function.Supplier;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;

import org.jboss.resteasy.reactive.server.ServerExceptionMapper;
import org.jboss.resteasy.reactive.server.core.ExceptionMapping;
import org.jboss.resteasy.reactive.server.processor.scanning.FeatureScanner;
import org.jboss.resteasy.reactive.server.vertx.test.framework.ResteasyReactiveUnitTest;
import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.restassured.RestAssured;

public class ExceptionWithoutMessageInCauseTest {

    @RegisterExtension
    static ResteasyReactiveUnitTest test = new ResteasyReactiveUnitTest()
            // the same predicate that Quarkus registers when Hibernate Reactive is present
            .addScanCustomizer(scanStep -> scanStep.addFeatureScanner((index, application) -> {
                application.getExceptionMappers().addNonBlockingProblem(
                        new ExceptionMapping.ExceptionTypeAndMessageContainsPredicate(IllegalStateException.class,
                                "HR000068"));
                return new FeatureScanner.FeatureScanResult(List.of());
            }))
            .setArchiveProducer(new Supplier<>() {
                @Override
                public JavaArchive get() {
                    return ShrinkWrap.create(JavaArchive.class)
                            .addClasses(Resource.class, CustomException.class, CustomExceptionMapper.class);
                }
            });

    @Test
    public void causeWithMessage() {
        RestAssured.get("/test/with-message")
                .then().statusCode(415);
    }

    @Test
    public void causeWithoutMessage() {
        RestAssured.get("/test/without-message")
                .then().statusCode(415);
    }

    @Path("test")
    public static class Resource {
        @GET
        @Path("with-message")
        public String withMessage() {
            throw removeStackTrace(new CustomException(new IllegalStateException("message")));
        }

        @GET
        @Path("without-message")
        public String withoutMessage() {
            throw removeStackTrace(new CustomException(new IllegalStateException()));
        }
    }

    public static class CustomException extends RuntimeException {
        public CustomException(Throwable cause) {
            super(cause);
        }
    }

    public static class CustomExceptionMapper {

        @ServerExceptionMapper
        public Response handle(CustomException e) {
            return Response.status(415).build();
        }
    }
}
