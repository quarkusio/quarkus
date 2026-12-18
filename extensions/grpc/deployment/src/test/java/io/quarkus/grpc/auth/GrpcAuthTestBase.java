package io.quarkus.grpc.auth;

import static com.example.security.Security.ThreadInfo.newBuilder;
import static io.quarkus.grpc.auth.BlockingHttpSecurityPolicy.BLOCK_REQUEST;
import static io.quarkus.security.spi.runtime.AuthorizationSuccessEvent.AUTHORIZATION_CONTEXT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;

import org.awaitility.Awaitility;
import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.example.security.SecuredService;
import com.example.security.Security;
import com.example.security.StreamObserverSecuredService;
import com.example.security.StreamObserverSecuredServiceGrpc;

import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import io.quarkus.grpc.GrpcClient;
import io.quarkus.grpc.GrpcClientUtils;
import io.quarkus.grpc.GrpcService;
import io.quarkus.security.Authenticated;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.ForbiddenException;
import io.quarkus.security.UnauthorizedException;
import io.quarkus.security.runtime.interceptor.check.AuthenticatedCheck;
import io.quarkus.security.runtime.interceptor.check.RolesAllowedCheck;
import io.quarkus.security.spi.runtime.AuthenticationFailureEvent;
import io.quarkus.security.spi.runtime.AuthenticationSuccessEvent;
import io.quarkus.security.spi.runtime.AuthorizationFailureEvent;
import io.quarkus.security.spi.runtime.AuthorizationSuccessEvent;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.common.annotation.Blocking;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import io.vertx.core.Context;

public abstract class GrpcAuthTestBase {

    public static final Metadata.Key<String> AUTHORIZATION = Metadata.Key.of("Authorization",
            Metadata.ASCII_STRING_MARSHALLER);
    private static final Metadata.Key<String> BLOCK_REQUEST_KEY = Metadata.Key.of(BLOCK_REQUEST,
            Metadata.ASCII_STRING_MARSHALLER);
    private static final String PROPS = "quarkus.security.users.embedded.enabled=true\n" +
            "quarkus.security.users.embedded.users.john=john\n" +
            "quarkus.security.users.embedded.roles.john=employees\n" +
            "quarkus.security.users.embedded.users.paul=paul\n" +
            "quarkus.security.users.embedded.roles.paul=interns\n" +
            "quarkus.security.users.embedded.plain-text=true\n" +
            "quarkus.http.auth.basic=true\n";

    protected static QuarkusExtensionTest createQuarkusExtensionTest(String extraProperty, boolean useGrpcAuthMechanism) {
        return new QuarkusExtensionTest().setArchiveProducer(
                () -> {
                    var props = PROPS;
                    if (extraProperty != null) {
                        props += extraProperty;
                    }
                    var jar = ShrinkWrap.create(JavaArchive.class)
                            .addClasses(Service.class, StreamObserverService.class, BlockingHttpSecurityPolicy.class,
                                    SecurityEventObserver.class)
                            .addPackage(SecuredService.class.getPackage())
                            .add(new StringAsset(props), "application.properties");
                    return useGrpcAuthMechanism ? jar.addClass(BasicGrpcSecurityMechanism.class) : jar;
                });
    }

    public static final String JOHN_BASIC_CREDS = "am9objpqb2hu";
    public static final String PAUL_BASIC_CREDS = "cGF1bDpwYXVs";

    @GrpcClient
    SecuredService securityClient;

    @GrpcClient("securityClient")
    StreamObserverSecuredService streamObserverSecurityClient;

    @Inject
    SecurityEventObserver securityEventObserver;

    @BeforeEach
    void clearEvents() {
        securityEventObserver.getStorage().clear();
    }

    @Test
    void shouldSecureUniEndpoint() {
        Metadata headers = new Metadata();
        headers.put(AUTHORIZATION, "Basic " + JOHN_BASIC_CREDS);
        SecuredService client = GrpcClientUtils.attachHeaders(securityClient, headers);
        AtomicInteger resultCount = new AtomicInteger();
        client.unaryCall(Security.Container.newBuilder().setText("woo-hoo").build())
                .subscribe().with(e -> {
                    if (!e.getIsOnEventLoop()) {
                        Assertions.fail("Secured method should be run on event loop");
                    }
                    resultCount.incrementAndGet();
                });

        await().atMost(10, TimeUnit.SECONDS)
                .until(() -> resultCount.get() == 1);
        assertSecurityEventsFired("john");
    }

    @Test
    void shouldHandleAuthenticationFailure() {
        Metadata headers = new Metadata();
        headers.put(AUTHORIZATION, "Basic wrongcredentials");
        SecuredService client = GrpcClientUtils.attachHeaders(securityClient, headers);
        AtomicInteger authenticationFailedCount = new AtomicInteger();
        client.unaryCall(Security.Container.newBuilder().setText("woo-hoo").build())
                .subscribe().with(ti -> {
                }, error -> {
                    if (error instanceof StatusRuntimeException statusException) {
                        if (Status.UNAUTHENTICATED.getCode().equals(statusException.getStatus().getCode())) {
                            authenticationFailedCount.incrementAndGet();
                        } else {
                            Assertions.fail("Expected unauthenticated response status, got " + statusException.getStatus());
                        }
                    } else {
                        Assertions.fail("Expected 'StatusRuntimeException' exception, got " + error);
                    }
                });

        await().atMost(10, TimeUnit.SECONDS).until(() -> authenticationFailedCount.get() == 1);
        Awaitility.await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            AuthenticationFailureEvent authFailureEvent = securityEventObserver.getStorage().stream()
                    .filter(e -> e instanceof AuthenticationFailureEvent)
                    .map(e -> (AuthenticationFailureEvent) e)
                    .findFirst().orElse(null);
            Assertions.assertNotNull(authFailureEvent);
            Assertions.assertInstanceOf(AuthenticationFailedException.class, authFailureEvent.getAuthenticationFailure());
        });
    }

    @Test
    void shouldSecureBlockingUniEndpoint() {
        Metadata headers = new Metadata();
        headers.put(AUTHORIZATION, "Basic " + JOHN_BASIC_CREDS);
        SecuredService client = GrpcClientUtils.attachHeaders(securityClient, headers);
        AtomicInteger resultCount = new AtomicInteger();
        client.unaryCallBlocking(Security.Container.newBuilder().setText("woo-hoo").build())
                .subscribe().with(e -> {
                    if (e.getIsOnEventLoop()) {
                        Assertions.fail("Secured method annotated with @Blocking should be executed on worker thread");
                    }
                    resultCount.incrementAndGet();
                });

        await().atMost(10, TimeUnit.SECONDS)
                .until(() -> resultCount.get() == 1);
        assertSecurityEventsFired("john");
    }

    @Test
    void shouldSecureMultiEndpoint() {
        Metadata headers = new Metadata();
        headers.put(AUTHORIZATION, "Basic " + PAUL_BASIC_CREDS);
        SecuredService client = GrpcClientUtils.attachHeaders(securityClient, headers);
        List<Boolean> results = new CopyOnWriteArrayList<>();
        client.streamCall(Multi.createBy().repeating()
                .supplier(() -> (Security.Container.newBuilder().setText("woo-hoo").build())).atMost(4))
                .subscribe().with(e -> results.add(e.getIsOnEventLoop()));

        await().atMost(10, TimeUnit.SECONDS)
                .until(() -> results.size() == 5);

        assertThat(results.stream().filter(e -> !e)).isEmpty();
        assertSecurityEventsFired("paul");
    }

    @Test
    void shouldSecureBlockingMultiEndpoint() {
        Metadata headers = new Metadata();
        headers.put(AUTHORIZATION, "Basic " + PAUL_BASIC_CREDS);
        SecuredService client = GrpcClientUtils.attachHeaders(securityClient, headers);
        List<Boolean> results = new CopyOnWriteArrayList<>();
        client.streamCallBlocking(Multi.createBy().repeating()
                .supplier(() -> (Security.Container.newBuilder().setText("woo-hoo").build())).atMost(4))
                .subscribe().with(e -> results.add(e.getIsOnEventLoop()));

        await().atMost(10, TimeUnit.SECONDS)
                .until(() -> results.size() == 5);

        assertThat(results.stream().filter(e -> e)).isEmpty();
        assertSecurityEventsFired("paul");
    }

    @Test
    void shouldFailWithInvalidCredentials() {
        Metadata headers = new Metadata();
        headers.put(AUTHORIZATION, "Basic invalid creds");
        SecuredService client = GrpcClientUtils.attachHeaders(securityClient, headers);

        AtomicReference<Throwable> error = new AtomicReference<>();

        AtomicInteger resultCount = new AtomicInteger();
        client.unaryCall(Security.Container.newBuilder().setText("woo-hoo").build())
                .onFailure().invoke(error::set)
                .subscribe().with(e -> resultCount.incrementAndGet());

        await().atMost(10, TimeUnit.SECONDS)
                .until(() -> error.get() != null);
    }

    @Test
    void shouldFailWithUnauthenticatedWhenAnonymousCallsRolesAllowedMethod() {
        Metadata headers = new Metadata();
        headers.put(AUTHORIZATION, PAUL_BASIC_CREDS);
        SecuredService client = GrpcClientUtils.attachHeaders(securityClient, headers);

        AtomicReference<Throwable> error = new AtomicReference<>();

        AtomicInteger resultCount = new AtomicInteger();
        client.unaryCall(Security.Container.newBuilder().setText("woo-hoo").build())
                .onFailure().invoke(error::set)
                .subscribe().with(e -> resultCount.incrementAndGet());

        await().atMost(10, TimeUnit.SECONDS)
                .until(() -> error.get() != null);
        StatusRuntimeException statusRuntimeException = (StatusRuntimeException) error.get();
        assertThat(statusRuntimeException.getStatus().getCode()).isEqualTo(Status.Code.UNAUTHENTICATED);

        // we don't check exact count as HTTP Security policies are not supported when gRPC is running on separate server
        assertFalse(securityEventObserver.getStorage().isEmpty());
        // fails RolesAllowed check as the anonymous identity has no roles
        AuthorizationFailureEvent event = (AuthorizationFailureEvent) securityEventObserver
                .getStorage().get(securityEventObserver.getStorage().size() - 1);
        assertNotNull(event.getSecurityIdentity());
        assertTrue(event.getSecurityIdentity().isAnonymous());
        assertInstanceOf(UnauthorizedException.class, event.getAuthorizationFailure());
        assertEquals(RolesAllowedCheck.class.getName(), event.getAuthorizationContext());
    }

    @Test
    void shouldFailWithPermissionDeniedWhenRoleIsMissing() {
        // paul is authenticated, but the method requires the 'employees' role and paul only has the 'interns' role
        Metadata headers = new Metadata();
        headers.put(AUTHORIZATION, "Basic " + PAUL_BASIC_CREDS);
        SecuredService client = GrpcClientUtils.attachHeaders(securityClient, headers);

        StatusRuntimeException failure = assertCallFails(
                client.unaryCall(Security.Container.newBuilder().setText("woo-hoo").build()));

        AuthorizationFailureEvent event = awaitAuthorizationFailureEvent();
        assertThat(event.getSecurityIdentity().getPrincipal().getName()).isEqualTo("paul");
        assertThat(event.getAuthorizationFailure()).isInstanceOf(ForbiddenException.class);
        assertThat(event.getAuthorizationContext()).isEqualTo(RolesAllowedCheck.class.getName());
        assertThat(failure.getStatus().getCode()).isEqualTo(Status.Code.PERMISSION_DENIED);
    }

    @Test
    void shouldFailWithUnauthenticatedWhenAnonymousCallsAuthenticatedMethod() {
        StatusRuntimeException failure = assertCallFails(
                securityClient.authenticatedCall(Security.Container.newBuilder().setText("woo-hoo").build()));

        assertAnonymousIdentityFailedAuthenticatedCheck();
        assertThat(failure.getStatus().getCode()).isEqualTo(Status.Code.UNAUTHENTICATED);
    }

    @Test
    void shouldFailWithUnauthenticatedWhenAnonymousCallsAuthenticatedStreamObserverMethod() {
        StatusRuntimeException failure = assertCallFails(
                streamObserverSecurityClient.authenticatedCall(Security.Container.newBuilder().setText("woo-hoo").build()));

        assertAnonymousIdentityFailedAuthenticatedCheck();
        assertThat(failure.getStatus().getCode()).isEqualTo(Status.Code.UNAUTHENTICATED);
    }

    @Test
    void shouldSecureAuthenticatedMethods() {
        Metadata headers = new Metadata();
        headers.put(AUTHORIZATION, "Basic " + PAUL_BASIC_CREDS);
        Security.Container request = Security.Container.newBuilder().setText("woo-hoo").build();

        assertThat(GrpcClientUtils.attachHeaders(securityClient, headers).authenticatedCall(request)
                .await().atMost(Duration.ofSeconds(10))).isNotNull();
        assertThat(GrpcClientUtils.attachHeaders(streamObserverSecurityClient, headers).authenticatedCall(request)
                .await().atMost(Duration.ofSeconds(10))).isNotNull();
    }

    @Test
    void shouldSecureUniEndpointWithBlockingHttpSecurityPolicy() {
        Metadata headers = new Metadata();
        headers.put(AUTHORIZATION, "Basic " + JOHN_BASIC_CREDS);
        addBlockingHeaders(headers);
        SecuredService client = GrpcClientUtils.attachHeaders(securityClient, headers);
        AtomicInteger resultCount = new AtomicInteger();
        client.unaryCall(Security.Container.newBuilder().setText("woo-hoo").build())
                .subscribe().with(e -> {
                    if (!e.getIsOnEventLoop()) {
                        Assertions.fail("Secured method should be run on event loop");
                    }
                    resultCount.incrementAndGet();
                });

        await().atMost(10, TimeUnit.SECONDS)
                .until(() -> resultCount.get() == 1);
        assertSecurityEventsFired("john");
    }

    @Test
    void shouldSecureBlockingUniEndpointWithBlockingHttpSecurityPolicy() {
        Metadata headers = new Metadata();
        headers.put(AUTHORIZATION, "Basic " + JOHN_BASIC_CREDS);
        addBlockingHeaders(headers);
        SecuredService client = GrpcClientUtils.attachHeaders(securityClient, headers);
        AtomicInteger resultCount = new AtomicInteger();
        client.unaryCallBlocking(Security.Container.newBuilder().setText("woo-hoo").build())
                .subscribe().with(e -> {
                    if (e.getIsOnEventLoop()) {
                        Assertions.fail("Secured method annotated with @Blocking should be executed on worker thread");
                    }
                    resultCount.incrementAndGet();
                });

        await().atMost(10, TimeUnit.SECONDS)
                .until(() -> resultCount.get() == 1);
        assertSecurityEventsFired("john");
    }

    @Test
    void shouldSecureMultiEndpointWithBlockingHttpSecurityPolicy() {
        Metadata headers = new Metadata();
        headers.put(AUTHORIZATION, "Basic " + PAUL_BASIC_CREDS);
        addBlockingHeaders(headers);
        SecuredService client = GrpcClientUtils.attachHeaders(securityClient, headers);
        List<Boolean> results = new CopyOnWriteArrayList<>();
        client.streamCall(Multi.createBy().repeating()
                .supplier(() -> (Security.Container.newBuilder().setText("woo-hoo").build())).atMost(4))
                .subscribe().with(e -> {
                    results.add(e.getIsOnEventLoop());
                });

        await().atMost(10, TimeUnit.SECONDS)
                .until(() -> results.size() == 5);

        assertThat(results.stream().filter(e -> !e)).isEmpty();
        assertSecurityEventsFired("paul");
    }

    @Test
    void shouldSecureBlockingMultiEndpointWithBlockingHttpSecurityPolicy() {
        Metadata headers = new Metadata();
        headers.put(AUTHORIZATION, "Basic " + PAUL_BASIC_CREDS);
        addBlockingHeaders(headers);
        SecuredService client = GrpcClientUtils.attachHeaders(securityClient, headers);
        List<Boolean> results = new CopyOnWriteArrayList<>();
        client.streamCallBlocking(Multi.createBy().repeating()
                .supplier(() -> (Security.Container.newBuilder().setText("woo-hoo").build())).atMost(4))
                .subscribe().with(e -> results.add(e.getIsOnEventLoop()));

        await().atMost(10, TimeUnit.SECONDS)
                .until(() -> results.size() == 5);

        assertThat(results.stream().filter(e -> e)).isEmpty();
        assertSecurityEventsFired("paul");
    }

    private void assertSecurityEventsFired(String username) {
        // expect at least authentication success and RolesAllowed security check success
        // we don't check exact count as HTTP Security policies are not supported when gRPC is running on separate server
        assertTrue(securityEventObserver.getStorage().size() >= 2);
        assertTrue(securityEventObserver.getStorage().stream().anyMatch(e -> e instanceof AuthenticationSuccessEvent));
        AuthorizationSuccessEvent event = (AuthorizationSuccessEvent) securityEventObserver.getStorage()
                .get(securityEventObserver.getStorage().size() - 1);
        assertNotNull(event.getSecurityIdentity());
        assertEquals(username, event.getSecurityIdentity().getPrincipal().getName());
        assertEquals(RolesAllowedCheck.class.getName(), event.getEventProperties().get(AUTHORIZATION_CONTEXT));
    }

    private static StatusRuntimeException assertCallFails(Uni<Security.ThreadInfo> call) {
        StatusRuntimeException failure = catchThrowableOfType(StatusRuntimeException.class,
                () -> call.await().atMost(Duration.ofSeconds(10)));
        assertThat(failure).as("gRPC call failure").isNotNull();
        return failure;
    }

    private AuthorizationFailureEvent awaitAuthorizationFailureEvent() {
        return await().atMost(10, TimeUnit.SECONDS).until(() -> securityEventObserver.getStorage().stream()
                .filter(e -> e instanceof AuthorizationFailureEvent)
                .map(e -> (AuthorizationFailureEvent) e)
                .findFirst().orElse(null), Objects::nonNull);
    }

    private void assertAnonymousIdentityFailedAuthenticatedCheck() {
        AuthorizationFailureEvent event = awaitAuthorizationFailureEvent();
        assertThat(event.getSecurityIdentity().isAnonymous()).as("anonymous identity").isTrue();
        assertThat(event.getAuthorizationFailure()).isInstanceOf(UnauthorizedException.class);
        assertThat(event.getAuthorizationContext()).isEqualTo(AuthenticatedCheck.class.getName());
    }

    private static void addBlockingHeaders(Metadata headers) {
        headers.put(BLOCK_REQUEST_KEY, "ignored");
    }

    @GrpcService
    public static class Service implements SecuredService {
        @Override
        @RolesAllowed("employees")
        public Uni<Security.ThreadInfo> unaryCall(Security.Container request) {
            return Uni.createFrom()
                    .item(newBuilder().setIsOnEventLoop(Context.isOnEventLoopThread()).build());
        }

        @Override
        @RolesAllowed("interns")
        public Multi<Security.ThreadInfo> streamCall(Multi<Security.Container> request) {
            return Multi.createBy()
                    .repeating().supplier(() -> newBuilder().setIsOnEventLoop(Context.isOnEventLoopThread()).build())
                    .atMost(5);
        }

        @Blocking
        @Override
        @RolesAllowed("employees")
        public Uni<Security.ThreadInfo> unaryCallBlocking(Security.Container request) {
            return Uni.createFrom()
                    .item(newBuilder().setIsOnEventLoop(Context.isOnEventLoopThread()).build());
        }

        @Blocking
        @Override
        @RolesAllowed("interns")
        public Multi<Security.ThreadInfo> streamCallBlocking(Multi<Security.Container> request) {
            return Multi.createBy()
                    .repeating().supplier(() -> newBuilder().setIsOnEventLoop(Context.isOnEventLoopThread()).build())
                    .atMost(5);
        }

        @Override
        @Authenticated
        public Uni<Security.ThreadInfo> authenticatedCall(Security.Container request) {
            return Uni.createFrom()
                    .item(newBuilder().setIsOnEventLoop(Context.isOnEventLoopThread()).build());
        }
    }

    @GrpcService
    public static class StreamObserverService
            extends StreamObserverSecuredServiceGrpc.StreamObserverSecuredServiceImplBase {

        @Blocking
        @Override
        @Authenticated
        public void authenticatedCall(Security.Container request, StreamObserver<Security.ThreadInfo> responseObserver) {
            responseObserver.onNext(newBuilder().setIsOnEventLoop(Context.isOnEventLoopThread()).build());
            responseObserver.onCompleted();
        }
    }
}
