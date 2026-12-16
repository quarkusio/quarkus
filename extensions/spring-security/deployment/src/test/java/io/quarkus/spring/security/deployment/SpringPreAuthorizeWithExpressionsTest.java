package io.quarkus.spring.security.deployment;

import static io.quarkus.security.test.utils.IdentityMock.ADMIN;
import static io.quarkus.security.test.utils.IdentityMock.ANONYMOUS;
import static io.quarkus.security.test.utils.IdentityMock.USER;
import static io.quarkus.security.test.utils.SecurityTestUtils.assertFailureFor;
import static io.quarkus.security.test.utils.SecurityTestUtils.assertSuccess;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.security.ForbiddenException;
import io.quarkus.security.UnauthorizedException;
import io.quarkus.security.test.utils.AuthData;
import io.quarkus.security.test.utils.IdentityMock;
import io.quarkus.security.test.utils.SecurityTestUtils;
import io.quarkus.spring.security.deployment.springapp.BeanWithAndOrExpressions;
import io.quarkus.test.QuarkusExtensionTest;

public class SpringPreAuthorizeWithExpressionsTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot((jar) -> jar
                    .addClasses(
                            BeanWithAndOrExpressions.class,
                            IdentityMock.class,
                            AuthData.class,
                            SecurityTestUtils.class));

    @Inject
    private BeanWithAndOrExpressions bean;

    @Test
    public void testAllowedForUser() {
        assertFailureFor(() -> bean.allowedForUser("user"), UnauthorizedException.class, ANONYMOUS);
        assertFailureFor(() -> bean.allowedForUser("user"), ForbiddenException.class, ADMIN);
        assertSuccess(() -> bean.allowedForUser("user"), "allowedForUser", USER);
    }

    @Test
    public void testAllowedForUserOrAdmin() {
        assertFailureFor(() -> bean.allowedForUserOrAdmin(), UnauthorizedException.class, ANONYMOUS);
        assertSuccess(() -> bean.allowedForUserOrAdmin(), "allowedForUserOrAdmin", USER);
        assertSuccess(() -> bean.allowedForUserOrAdmin(), "allowedForUserOrAdmin", ADMIN);
    }

    @Test
    public void testAllowedForAdminOrAnonymous() {
        assertFailureFor(() -> bean.allowedForAdminOrAnonymous(), ForbiddenException.class, USER);
        assertSuccess(() -> bean.allowedForAdminOrAnonymous(), "allowedForAdminOrAnonymous", ANONYMOUS);
        assertSuccess(() -> bean.allowedForAdminOrAnonymous(), "allowedForAdminOrAnonymous", ADMIN);
    }

    @Test
    public void testAllowedForUserWithSymbolicAnd() {
        assertFailureFor(() -> bean.allowedForUserWithSymbolicAnd("user"), UnauthorizedException.class, ANONYMOUS);
        assertFailureFor(() -> bean.allowedForUserWithSymbolicAnd("user"), ForbiddenException.class, ADMIN);
        assertFailureFor(() -> bean.allowedForUserWithSymbolicAnd("other"), ForbiddenException.class, USER);
        assertSuccess(() -> bean.allowedForUserWithSymbolicAnd("user"), "allowedForUserWithSymbolicAnd", USER);
    }

    @Test
    public void testAllowedForNobodyWithSymbolicAnd() {
        assertFailureFor(() -> bean.allowedForNobodyWithSymbolicAnd(), UnauthorizedException.class, ANONYMOUS);
        assertFailureFor(() -> bean.allowedForNobodyWithSymbolicAnd(), ForbiddenException.class, USER);
        assertFailureFor(() -> bean.allowedForNobodyWithSymbolicAnd(), ForbiddenException.class, ADMIN);
    }

    @Test
    public void testAllowedForAdminOrAnonymousWithSymbolicOr() {
        assertFailureFor(() -> bean.allowedForAdminOrAnonymousWithSymbolicOr(), ForbiddenException.class, USER);
        assertSuccess(() -> bean.allowedForAdminOrAnonymousWithSymbolicOr(), "allowedForAdminOrAnonymousWithSymbolicOr",
                ANONYMOUS);
        assertSuccess(() -> bean.allowedForAdminOrAnonymousWithSymbolicOr(), "allowedForAdminOrAnonymousWithSymbolicOr",
                ADMIN);
    }
}
