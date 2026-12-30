package io.quarkus.security.test.cdi;

import static io.quarkus.security.test.utils.IdentityMock.ADMIN;
import static io.quarkus.security.test.utils.IdentityMock.ANONYMOUS;
import static io.quarkus.security.test.utils.IdentityMock.USER;
import static io.quarkus.security.test.utils.SecurityTestUtils.assertFailureFor;
import static io.quarkus.security.test.utils.SecurityTestUtils.assertSuccess;

import java.util.List;

import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.security.Authenticated;
import io.quarkus.security.ForbiddenException;
import io.quarkus.security.UnauthorizedException;
import io.quarkus.security.spi.SecuredInterfaceAnnotationBuildItem;
import io.quarkus.security.test.cdi.securedinterface.SecuredRepository;
import io.quarkus.security.test.utils.AuthData;
import io.quarkus.security.test.utils.IdentityMock;
import io.quarkus.security.test.utils.SecurityTestUtils;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * The security annotations of a secured interface also apply to its default methods, whether the security annotation
 * is declared on the interface or on the default method, and whether the default method is implemented or not.
 */
public class InterfaceSecurityDefaultMethodTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(SecuredRepository.class, BookRepository.class, BookRepositoryImpl.class,
                            GenericParentRepository.class, AuthorRepository.class, AuthorRepositoryImpl.class,
                            IdentityMock.class, AuthData.class, SecurityTestUtils.class))
            // the security annotations of interfaces are only taken into account for the interfaces an extension asks for
            .addBuildChainCustomizer(buildChainBuilder -> buildChainBuilder
                    .addBuildStep(context -> context
                            .produce(SecuredInterfaceAnnotationBuildItem.ofClassAnnotation(SecuredRepository.class.getName())))
                    .produces(SecuredInterfaceAnnotationBuildItem.class).build());

    @Inject
    BookRepository bookRepository;

    @Inject
    AuthorRepository authorRepository;

    @Test
    public void testAbstractMethodSecuredByClassLevelAnnotation() {
        assertFailureFor(() -> bookRepository.find("name"), UnauthorizedException.class, ANONYMOUS);
        assertSuccess(() -> bookRepository.find("name"), "found", USER);
    }

    @Test
    public void testDefaultMethodSecuredByClassLevelAnnotation() {
        assertFailureFor(() -> bookRepository.findDefault("name"), UnauthorizedException.class, ANONYMOUS);
        assertSuccess(() -> bookRepository.findDefault("name"), "default", USER);
    }

    @Test
    public void testImplementedDefaultMethodSecuredByClassLevelAnnotation() {
        assertFailureFor(() -> bookRepository.findImplementedDefault("name"), UnauthorizedException.class, ANONYMOUS);
        assertSuccess(() -> bookRepository.findImplementedDefault("name"), "implemented", USER);
    }

    @Test
    public void testDefaultMethodWithSecurityAnnotation() {
        assertFailureFor(() -> bookRepository.deleteDefault("name"), UnauthorizedException.class, ANONYMOUS);
        assertFailureFor(() -> bookRepository.deleteDefault("name"), ForbiddenException.class, USER);
        assertSuccess(() -> bookRepository.deleteDefault("name"), "default", ADMIN);
    }

    @Test
    public void testImplementedDefaultMethodWithSecurityAnnotation() {
        assertFailureFor(() -> bookRepository.deleteImplementedDefault("name"), UnauthorizedException.class, ANONYMOUS);
        assertFailureFor(() -> bookRepository.deleteImplementedDefault("name"), ForbiddenException.class, USER);
        assertSuccess(() -> bookRepository.deleteImplementedDefault("name"), "implemented", ADMIN);
    }

    @Test
    public void testDefaultMethodOfParentInterface() {
        // secured by the class-level annotation of the parent interface
        assertFailureFor(() -> authorRepository.findAllDefault(List.of("name")), UnauthorizedException.class, ANONYMOUS);
        assertSuccess(() -> authorRepository.findAllDefault(List.of("name")), "default", USER);
        // secured by its own annotation
        assertFailureFor(() -> authorRepository.deleteAllDefault(List.of("name")), UnauthorizedException.class,
                ANONYMOUS);
        assertFailureFor(() -> authorRepository.deleteAllDefault(List.of("name")), ForbiddenException.class, USER);
        assertSuccess(() -> authorRepository.deleteAllDefault(List.of("name")), "default", ADMIN);
    }

    @Authenticated
    @SecuredRepository
    public interface BookRepository {

        String find(String name);

        default String findDefault(String name) {
            return "default";
        }

        default String findImplementedDefault(String name) {
            return "default";
        }

        @RolesAllowed("admin")
        default String deleteDefault(String name) {
            return "default";
        }

        @RolesAllowed("admin")
        default String deleteImplementedDefault(String name) {
            return "default";
        }
    }

    @ApplicationScoped
    public static class BookRepositoryImpl implements BookRepository {

        @Override
        public String find(String name) {
            return "found";
        }

        @Override
        public String findImplementedDefault(String name) {
            return "implemented";
        }

        @Override
        public String deleteImplementedDefault(String name) {
            return "implemented";
        }
    }

    @Authenticated
    public interface GenericParentRepository<T> {

        default String findAllDefault(List<T> entities) {
            return "default";
        }

        @RolesAllowed("admin")
        default String deleteAllDefault(List<T> entities) {
            return "default";
        }
    }

    @SecuredRepository
    public interface AuthorRepository extends GenericParentRepository<String> {
    }

    @ApplicationScoped
    public static class AuthorRepositoryImpl implements AuthorRepository {
    }
}
