package io.quarkus.security.test.cdi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.annotation.security.DenyAll;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.security.spi.SecuredInterfaceAnnotationBuildItem;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Type variables are currently not supported for secured interfaces, and that includes arrays of type variables:
 * the build must fail rather than silently leave the implementation unsecured.
 */
public class SecurityAnnotationWithArrayOfTypeVariableValidationFailureTest {

    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest().setArchiveProducer(() -> ShrinkWrap
            .create(JavaArchive.class)
            .addClasses(SecuredInterface.class, Repository.class, SecuredInterfaceImpl.class))
            .assertException(throwable -> {
                assertThat(throwable).isInstanceOf(RuntimeException.class);
                assertThat(throwable.getMessage())
                        .contains("Unable to determine if the")
                        .contains("SecuredInterfaceImpl#securedMethod")
                        .contains("method should inherit security annotation")
                        .contains("SecuredInterface#securedMethod");
            })
            .addBuildChainCustomizer(buildChainBuilder -> buildChainBuilder
                    .addBuildStep(context -> context
                            .produce(SecuredInterfaceAnnotationBuildItem.ofClassAnnotation(Repository.class.getName())))
                    .produces(SecuredInterfaceAnnotationBuildItem.class).build());

    @Test
    public void runTest() {
        fail("This test should not run");
    }

    @Repository
    public interface SecuredInterface<T> {

        @DenyAll
        Object securedMethod(T[] entities);

    }

    public static class SecuredInterfaceImpl implements SecuredInterface<String> {

        @Override
        public Object securedMethod(String[] entities) {
            return null;
        }
    }

    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    public @interface Repository {

    }
}
