package io.quarkus.security.test.cdi;

import static io.quarkus.security.test.utils.IdentityMock.ADMIN;
import static io.quarkus.security.test.utils.IdentityMock.ANONYMOUS;
import static io.quarkus.security.test.utils.IdentityMock.USER;
import static io.quarkus.security.test.utils.SecurityTestUtils.assertFailureFor;
import static io.quarkus.security.test.utils.SecurityTestUtils.assertSuccess;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;

import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.security.ForbiddenException;
import io.quarkus.security.UnauthorizedException;
import io.quarkus.security.spi.SecuredInterfaceAnnotationBuildItem;
import io.quarkus.security.test.utils.AuthData;
import io.quarkus.security.test.utils.IdentityMock;
import io.quarkus.security.test.utils.SecurityTestUtils;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * The security annotations of an interface method apply to its implementation, also when the type annotations of
 * the parameters are not the same on both sides, which is what annotation processors generating the implementation
 * of an interface (e.g. Jakarta Data repositories) may produce.
 */
public class InterfaceSecurityWithTypeAnnotationsTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(Checked.class, SecuredRepository.class, BookRepository.class, BookRepositoryImpl.class,
                            IdentityMock.class, AuthData.class, SecurityTestUtils.class))
            // the security annotations of interfaces are only taken into account for the interfaces an extension asks for
            .addBuildChainCustomizer(buildChainBuilder -> buildChainBuilder
                    .addBuildStep(context -> context
                            .produce(SecuredInterfaceAnnotationBuildItem.ofClassAnnotation(SecuredRepository.class.getName())))
                    .produces(SecuredInterfaceAnnotationBuildItem.class).build());

    @Inject
    BookRepository bookRepository;

    @Test
    public void testTypeAnnotationOnTypeArgument() {
        assertFailureFor(() -> bookRepository.saveAll(List.of("book")), UnauthorizedException.class, ANONYMOUS);
        assertFailureFor(() -> bookRepository.saveAll(List.of("book")), ForbiddenException.class, USER);
        assertSuccess(() -> bookRepository.saveAll(List.of("book")), "saved", ADMIN);
    }

    @Test
    public void testTypeAnnotationOnParameterType() {
        assertFailureFor(() -> bookRepository.save("book"), UnauthorizedException.class, ANONYMOUS);
        assertFailureFor(() -> bookRepository.save("book"), ForbiddenException.class, USER);
        assertSuccess(() -> bookRepository.save("book"), "saved", ADMIN);
    }

    @Target(ElementType.TYPE_USE)
    @Retention(RetentionPolicy.RUNTIME)
    public @interface Checked {
    }

    @Target(ElementType.TYPE)
    @Retention(RetentionPolicy.RUNTIME)
    public @interface SecuredRepository {
    }

    @SecuredRepository
    public interface BookRepository {

        @RolesAllowed("admin")
        String saveAll(List<@Checked String> books);

        @RolesAllowed("admin")
        String save(@Checked String book);
    }

    @ApplicationScoped
    public static class BookRepositoryImpl implements BookRepository {

        @Override
        public String saveAll(List<String> books) {
            return "saved";
        }

        @Override
        public String save(String book) {
            return "saved";
        }
    }
}
