package io.quarkus.security.test.cdi;

import static io.quarkus.security.test.utils.IdentityMock.ADMIN;
import static io.quarkus.security.test.utils.IdentityMock.ANONYMOUS;
import static io.quarkus.security.test.utils.IdentityMock.USER;
import static io.quarkus.security.test.utils.SecurityTestUtils.assertFailureFor;
import static io.quarkus.security.test.utils.SecurityTestUtils.assertSuccess;

import java.util.function.Supplier;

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
 * When a secured method is overridden in a sub-interface with another security annotation, the security annotation
 * of the sub-interface applies to the implementation, whatever the names of the interfaces (several pairs of
 * interfaces are tested as the selection used to depend on them).
 */
public class InterfaceSecurityOverriddenInSubInterfaceTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(SecuredRepository.class, ParentA.class, ChildA.class, ChildAImpl.class, BaseRepository.class,
                            BookRepository.class, BookRepositoryImpl.class, Zeta.class, Alpha.class, AlphaImpl.class,
                            StrictParent.class, LenientChild.class, LenientChildImpl.class, SameAnnotationParent.class,
                            SameAnnotationChild.class, SameAnnotationChildImpl.class, GrandParent.class,
                            MiddleParent.class, GrandChild.class, GrandChildImpl.class, FirstRepository.class,
                            SecondRepository.class, FirstAndSecondRepositoryImpl.class,
                            IdentityMock.class, AuthData.class, SecurityTestUtils.class))
            // the security annotations of interfaces are only taken into account for the interfaces an extension asks for
            .addBuildChainCustomizer(buildChainBuilder -> buildChainBuilder
                    .addBuildStep(context -> context
                            .produce(SecuredInterfaceAnnotationBuildItem.ofClassAnnotation(SecuredRepository.class.getName())))
                    .produces(SecuredInterfaceAnnotationBuildItem.class).build());

    @Inject
    ChildA childA;

    @Inject
    BookRepository bookRepository;

    @Inject
    Alpha alpha;

    @Inject
    LenientChild lenientChild;

    @Inject
    GrandChild grandChild;

    @Inject
    SameAnnotationChild sameAnnotationChild;

    @Inject
    FirstAndSecondRepositoryImpl firstAndSecondRepository;

    @Test
    public void testStricterSubInterface() {
        assertStricterSubInterface(() -> childA.find("name"));
        assertStricterSubInterface(() -> bookRepository.find("name"));
        assertStricterSubInterface(() -> alpha.find("name"));
    }

    @Test
    public void testSameSecurityAnnotationWithAnotherValue() {
        assertStricterSubInterface(() -> sameAnnotationChild.find("name"));
    }

    @Test
    public void testMoreLenientSubInterface() {
        assertFailureFor(() -> lenientChild.find("name"), UnauthorizedException.class, ANONYMOUS);
        assertSuccess(() -> lenientChild.find("name"), "found", USER);
        assertSuccess(() -> lenientChild.find("name"), "found", ADMIN);
    }

    @Test
    public void testSeveralLevelsOfInterfaces() {
        // the method is secured in the grandparent and in the grandchild
        assertStricterSubInterface(() -> grandChild.find("name"));
        // the method is only secured in the grandparent
        assertFailureFor(() -> grandChild.count(), UnauthorizedException.class, ANONYMOUS);
        assertSuccess(() -> grandChild.count(), "counted", USER);
    }

    @Test
    public void testUnrelatedInterfacesWithSameSecurityAnnotation() {
        assertStricterSubInterface(() -> firstAndSecondRepository.find("name"));
    }

    private static void assertStricterSubInterface(Supplier<String> find) {
        assertFailureFor(find::get, UnauthorizedException.class, ANONYMOUS);
        assertFailureFor(find::get, ForbiddenException.class, USER);
        assertSuccess(find, "found", ADMIN);
    }

    public interface ParentA {

        @Authenticated
        String find(String name);
    }

    @SecuredRepository
    public interface ChildA extends ParentA {

        @Override
        @RolesAllowed("admin")
        String find(String name);
    }

    @ApplicationScoped
    public static class ChildAImpl implements ChildA {

        @Override
        public String find(String name) {
            return "found";
        }
    }

    public interface BaseRepository {

        @Authenticated
        String find(String name);
    }

    @SecuredRepository
    public interface BookRepository extends BaseRepository {

        @Override
        @RolesAllowed("admin")
        String find(String name);
    }

    @ApplicationScoped
    public static class BookRepositoryImpl implements BookRepository {

        @Override
        public String find(String name) {
            return "found";
        }
    }

    public interface Zeta {

        @Authenticated
        String find(String name);
    }

    @SecuredRepository
    public interface Alpha extends Zeta {

        @Override
        @RolesAllowed("admin")
        String find(String name);
    }

    @ApplicationScoped
    public static class AlphaImpl implements Alpha {

        @Override
        public String find(String name) {
            return "found";
        }
    }

    public interface StrictParent {

        @RolesAllowed("admin")
        String find(String name);
    }

    @SecuredRepository
    public interface LenientChild extends StrictParent {

        @Override
        @Authenticated
        String find(String name);
    }

    @ApplicationScoped
    public static class LenientChildImpl implements LenientChild {

        @Override
        public String find(String name) {
            return "found";
        }
    }

    public interface SameAnnotationParent {

        @RolesAllowed("user")
        String find(String name);
    }

    @SecuredRepository
    public interface SameAnnotationChild extends SameAnnotationParent {

        @Override
        @RolesAllowed("admin")
        String find(String name);
    }

    @ApplicationScoped
    public static class SameAnnotationChildImpl implements SameAnnotationChild {

        @Override
        public String find(String name) {
            return "found";
        }
    }

    public interface GrandParent {

        @Authenticated
        String find(String name);

        @Authenticated
        String count();
    }

    public interface MiddleParent extends GrandParent {
    }

    @SecuredRepository
    public interface GrandChild extends MiddleParent {

        @Override
        @RolesAllowed("admin")
        String find(String name);
    }

    @ApplicationScoped
    public static class GrandChildImpl implements GrandChild {

        @Override
        public String find(String name) {
            return "found";
        }

        @Override
        public String count() {
            return "counted";
        }
    }

    @SecuredRepository
    public interface FirstRepository {

        @RolesAllowed("admin")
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
