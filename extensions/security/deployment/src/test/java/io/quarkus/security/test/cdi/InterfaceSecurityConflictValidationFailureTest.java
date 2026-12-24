package io.quarkus.security.test.cdi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.security.Authenticated;
import io.quarkus.security.spi.SecuredInterfaceAnnotationBuildItem;
import io.quarkus.security.test.cdi.securedinterface.SecuredRepository;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * When a method implements methods that unrelated interfaces secure differently, there is no way to tell which
 * security annotation applies: the build must fail rather than pick one of them.
 */
public class InterfaceSecurityConflictValidationFailureTest {

    @RegisterExtension
    static QuarkusExtensionTest test = new QuarkusExtensionTest().setArchiveProducer(() -> ShrinkWrap
            .create(JavaArchive.class)
            .addClasses(SecuredRepository.class, FirstRepository.class, SecondRepository.class,
                    FirstAndSecondRepositoryImpl.class))
            .assertException(throwable -> {
                assertThat(throwable).isInstanceOf(RuntimeException.class);
                assertThat(throwable.getMessage())
                        .contains("Unable to determine the security annotations of the")
                        .contains("FirstAndSecondRepositoryImpl#find")
                        .contains("FirstRepository#find")
                        .contains("SecondRepository#find")
                        .contains("which are secured differently");
            })
            .addBuildChainCustomizer(buildChainBuilder -> buildChainBuilder
                    .addBuildStep(context -> context
                            .produce(SecuredInterfaceAnnotationBuildItem.ofClassAnnotation(SecuredRepository.class.getName())))
                    .produces(SecuredInterfaceAnnotationBuildItem.class).build());

    @Test
    public void runTest() {
        fail("This test should not run");
    }

    @SecuredRepository
    public interface FirstRepository {

        @Authenticated
        String find(String name);
    }

    @SecuredRepository
    public interface SecondRepository {

        @RolesAllowed("admin")
        String find(String name);
    }

    @ApplicationScoped
    public static class FirstAndSecondRepositoryImpl implements FirstRepository, SecondRepository {

        @Override
        public String find(String name) {
            return "found";
        }
    }
}
