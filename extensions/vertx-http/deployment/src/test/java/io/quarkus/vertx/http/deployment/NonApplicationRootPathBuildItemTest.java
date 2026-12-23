package io.quarkus.vertx.http.deployment;

import java.util.Optional;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.quarkus.deployment.builditem.LaunchModeBuildItem;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.vertx.http.runtime.management.ManagementInterfaceBuildTimeConfig;
import io.smallrye.config.ConfigInstanceBuilder;

class NonApplicationRootPathBuildItemTest {

    @Test
    void resolvePathWithSlashRelativeQ() {
        NonApplicationRootPathBuildItem buildItem = new NonApplicationRootPathBuildItem("/", "q", null);
        Assertions.assertTrue(buildItem.isDedicatedRouterRequired());
        Assertions.assertTrue(buildItem.attachedToMainRouter);
        Assertions.assertEquals("/q/", buildItem.getVertxRouterPath());
        Assertions.assertEquals("/", buildItem.httpRootPath.getPath());
        Assertions.assertEquals("/q/", buildItem.nonApplicationRootPath.getPath());
        Assertions.assertNotEquals(buildItem.httpRootPath, buildItem.nonApplicationRootPath);

        Assertions.assertEquals("/q/foo", buildItem.resolvePath("foo"));
        Assertions.assertEquals("/q/foo/sub/path", buildItem.resolvePath("foo/sub/path"));
        Assertions.assertEquals("/foo", buildItem.resolvePath("/foo"));
        Assertions.assertEquals("/foo/sub/path", buildItem.resolvePath("/foo/sub/path"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> buildItem.resolvePath("../foo"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> buildItem.resolvePath(""));
    }

    @Test
    void resolvePathWithSlashAbsoluteQ() {
        NonApplicationRootPathBuildItem buildItem = new NonApplicationRootPathBuildItem("/", "/q", null);
        Assertions.assertTrue(buildItem.isDedicatedRouterRequired());
        Assertions.assertTrue(buildItem.attachedToMainRouter);
        Assertions.assertEquals("/q/", buildItem.getVertxRouterPath());
        Assertions.assertEquals("/", buildItem.httpRootPath.getPath());
        Assertions.assertEquals("/q/", buildItem.nonApplicationRootPath.getPath());
        Assertions.assertNotEquals(buildItem.httpRootPath, buildItem.nonApplicationRootPath);

        Assertions.assertEquals("/q/foo", buildItem.resolvePath("foo"));
        Assertions.assertEquals("/foo", buildItem.resolvePath("/foo"));
    }

    @Test
    void resolvePathWithSlashAppWithRelativeQ() {
        NonApplicationRootPathBuildItem buildItem = new NonApplicationRootPathBuildItem("/app", "q", null);
        Assertions.assertTrue(buildItem.isDedicatedRouterRequired());
        Assertions.assertTrue(buildItem.attachedToMainRouter);
        Assertions.assertEquals("/q/", buildItem.getVertxRouterPath());
        Assertions.assertEquals("/app/", buildItem.httpRootPath.getPath());
        Assertions.assertEquals("/app/q/", buildItem.nonApplicationRootPath.getPath());
        Assertions.assertNotEquals(buildItem.httpRootPath, buildItem.nonApplicationRootPath);

        Assertions.assertEquals("/app/q/foo", buildItem.resolvePath("foo"));
        Assertions.assertEquals("/foo", buildItem.resolvePath("/foo"));
    }

    @Test
    void resolvePathWithSlashAppWithAbsoluteQ() {
        NonApplicationRootPathBuildItem buildItem = new NonApplicationRootPathBuildItem("/app", "/q", null);
        Assertions.assertTrue(buildItem.isDedicatedRouterRequired());
        Assertions.assertFalse(buildItem.attachedToMainRouter);
        Assertions.assertEquals("/q/", buildItem.getVertxRouterPath());
        Assertions.assertEquals("/app/", buildItem.httpRootPath.getPath());
        Assertions.assertEquals("/q/", buildItem.nonApplicationRootPath.getPath());
        Assertions.assertNotEquals(buildItem.httpRootPath, buildItem.nonApplicationRootPath);

        Assertions.assertEquals("/q/foo", buildItem.resolvePath("foo"));
        Assertions.assertEquals("/foo", buildItem.resolvePath("/foo"));
    }

    @Test
    void resolvePathWithSlashEmpty() {
        NonApplicationRootPathBuildItem buildItem = new NonApplicationRootPathBuildItem("/", "", null);
        Assertions.assertFalse(buildItem.isDedicatedRouterRequired());
        Assertions.assertTrue(buildItem.attachedToMainRouter);
        Assertions.assertEquals("/", buildItem.getVertxRouterPath());
        Assertions.assertEquals("/", buildItem.httpRootPath.getPath());
        Assertions.assertEquals("/", buildItem.nonApplicationRootPath.getPath());
        Assertions.assertEquals(buildItem.httpRootPath, buildItem.nonApplicationRootPath);

        Assertions.assertEquals("/foo", buildItem.resolvePath("foo"));
        Assertions.assertEquals("/foo", buildItem.resolvePath("/foo"));
    }

    @Test
    void resolvePathWithSlashWithSlash() {
        NonApplicationRootPathBuildItem buildItem = new NonApplicationRootPathBuildItem("/", "/", null);
        Assertions.assertFalse(buildItem.isDedicatedRouterRequired());
        Assertions.assertTrue(buildItem.attachedToMainRouter);
        Assertions.assertEquals("/", buildItem.getVertxRouterPath());
        Assertions.assertEquals("/", buildItem.httpRootPath.getPath());
        Assertions.assertEquals("/", buildItem.nonApplicationRootPath.getPath());
        Assertions.assertEquals(buildItem.httpRootPath, buildItem.nonApplicationRootPath);

        Assertions.assertEquals("/foo", buildItem.resolvePath("foo"));
        Assertions.assertEquals("/foo", buildItem.resolvePath("/foo"));
    }

    @Test
    void resolvePathWithSlashWithSlashQWithWildcards() {
        NonApplicationRootPathBuildItem buildItem = new NonApplicationRootPathBuildItem("/", "/q", null);
        Assertions.assertEquals("/q/foo/*", buildItem.resolvePath("foo/*"));
        Assertions.assertEquals("/foo/*", buildItem.resolvePath("/foo/*"));
    }

    @Test
    void resolveManagementPathWithRelativeRootPath() {
        ManagementInterfaceBuildTimeConfig managementBuildTimeConfig = managementConfig(true,
                "management");
        LaunchModeBuildItem launchModeBuildItem = new LaunchModeBuildItem(LaunchMode.NORMAL, Optional.empty(), false,
                Optional.empty(), false);

        NonApplicationRootPathBuildItem buildItem = new NonApplicationRootPathBuildItem("/", "q",
                managementBuildTimeConfig.rootPath());
        Assertions.assertEquals("/management/", buildItem.getManagementRootPath());
        Assertions.assertEquals("http://localhost:9000/management/foo",
                buildItem.resolveManagementPath("foo", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertEquals("http://localhost:9000/management/foo/sub/path",
                buildItem.resolveManagementPath("foo/sub/path", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertEquals("http://localhost:9000/foo",
                buildItem.resolveManagementPath("/foo", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertEquals("http://localhost:9000/foo/sub/path",
                buildItem.resolveManagementPath("/foo/sub/path", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> buildItem.resolveManagementPath("../foo", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> buildItem.resolveManagementPath("", managementBuildTimeConfig, launchModeBuildItem));
    }

    @Test
    void resolveManagementPathWithRelativeRootPathInTestMode() {
        ManagementInterfaceBuildTimeConfig managementBuildTimeConfig = managementConfig(true,
                "management");
        LaunchModeBuildItem launchModeBuildItem = new LaunchModeBuildItem(LaunchMode.NORMAL, Optional.empty(), false,
                Optional.empty(), true);

        NonApplicationRootPathBuildItem buildItem = new NonApplicationRootPathBuildItem("/", "q",
                managementBuildTimeConfig.rootPath());
        Assertions.assertEquals("/management/", buildItem.getManagementRootPath());
        Assertions.assertEquals("http://localhost:9001/management/foo",
                buildItem.resolveManagementPath("foo", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertEquals("http://localhost:9001/management/foo/sub/path",
                buildItem.resolveManagementPath("foo/sub/path", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertEquals("http://localhost:9001/foo",
                buildItem.resolveManagementPath("/foo", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertEquals("http://localhost:9001/foo/sub/path",
                buildItem.resolveManagementPath("/foo/sub/path", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> buildItem.resolveManagementPath("../foo", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> buildItem.resolveManagementPath("", managementBuildTimeConfig, launchModeBuildItem));
    }

    @Test
    void resolveManagementPathWithRelativeRootPathAndWithManagementDisabled() {
        ManagementInterfaceBuildTimeConfig managementBuildTimeConfig = managementConfig(
                false, "management");
        LaunchModeBuildItem launchModeBuildItem = new LaunchModeBuildItem(LaunchMode.NORMAL, Optional.empty(), false,
                Optional.empty(), false);

        NonApplicationRootPathBuildItem buildItem = new NonApplicationRootPathBuildItem("/", "q", null);

        Assertions.assertEquals("/q/", buildItem.getManagementRootPath());
        Assertions.assertEquals("/q/foo",
                buildItem.resolveManagementPath("foo", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertEquals("/q/foo/sub/path",
                buildItem.resolveManagementPath("foo/sub/path", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertEquals("/foo",
                buildItem.resolveManagementPath("/foo", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertEquals("/foo/sub/path",
                buildItem.resolveManagementPath("/foo/sub/path", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> buildItem.resolveManagementPath("../foo", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> buildItem.resolveManagementPath("", managementBuildTimeConfig, launchModeBuildItem));
    }

    @Test
    void resolveManagementPathWithAbsoluteRootPath() {
        ManagementInterfaceBuildTimeConfig managementBuildTimeConfig = managementConfig(true,
                "/management");
        LaunchModeBuildItem launchModeBuildItem = new LaunchModeBuildItem(LaunchMode.NORMAL, Optional.empty(), false,
                Optional.empty(), false);

        NonApplicationRootPathBuildItem buildItem = new NonApplicationRootPathBuildItem("/", "/q",
                managementBuildTimeConfig.rootPath());
        Assertions.assertEquals("/management/", buildItem.getManagementRootPath());
        Assertions.assertEquals("http://localhost:9000/management/foo",
                buildItem.resolveManagementPath("foo", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertEquals("http://localhost:9000/management/foo/sub/path",
                buildItem.resolveManagementPath("foo/sub/path", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertEquals("http://localhost:9000/foo",
                buildItem.resolveManagementPath("/foo", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertEquals("http://localhost:9000/foo/sub/path",
                buildItem.resolveManagementPath("/foo/sub/path", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> buildItem.resolveManagementPath("../foo", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> buildItem.resolveManagementPath("", managementBuildTimeConfig, launchModeBuildItem));
    }

    @Test
    void resolveManagementPathWithEmptyRootPath() {
        ManagementInterfaceBuildTimeConfig managementBuildTimeConfig = managementConfig(true,
                "");
        LaunchModeBuildItem launchModeBuildItem = new LaunchModeBuildItem(LaunchMode.NORMAL, Optional.empty(), false,
                Optional.empty(), false);

        NonApplicationRootPathBuildItem buildItem = new NonApplicationRootPathBuildItem("/", "/q",
                managementBuildTimeConfig.rootPath());
        Assertions.assertEquals("/", buildItem.getManagementRootPath());
        Assertions.assertEquals("http://localhost:9000/foo",
                buildItem.resolveManagementPath("foo", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertEquals("http://localhost:9000/foo/sub/path",
                buildItem.resolveManagementPath("foo/sub/path", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertEquals("http://localhost:9000/foo",
                buildItem.resolveManagementPath("/foo", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertEquals("http://localhost:9000/foo/sub/path",
                buildItem.resolveManagementPath("/foo/sub/path", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> buildItem.resolveManagementPath("../foo", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> buildItem.resolveManagementPath("", managementBuildTimeConfig, launchModeBuildItem));
    }

    @Test
    void resolveManagementPathWithWithWildcards() {
        ManagementInterfaceBuildTimeConfig managementBuildTimeConfig = managementConfig(true,
                "/management");
        LaunchModeBuildItem launchModeBuildItem = new LaunchModeBuildItem(LaunchMode.NORMAL, Optional.empty(), false,
                Optional.empty(), false);

        NonApplicationRootPathBuildItem buildItem = new NonApplicationRootPathBuildItem("/", "/q",
                managementBuildTimeConfig.rootPath());
        Assertions.assertEquals("http://localhost:9000/management/foo/*",
                buildItem.resolveManagementPath("foo/*", managementBuildTimeConfig, launchModeBuildItem));
        Assertions.assertEquals("http://localhost:9000/foo/*",
                buildItem.resolveManagementPath("/foo/*", managementBuildTimeConfig, launchModeBuildItem));
    }

    @Test
    void resolvePathOfManagementRoute() {
        NonApplicationRootPathBuildItem buildItem = new NonApplicationRootPathBuildItem("/app", "q", "management");
        Assertions.assertEquals("/management/foo", buildItem.resolveManagementPath("foo"));
        Assertions.assertEquals("/foo", buildItem.resolveManagementPath("/foo"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> buildItem.resolveManagementPath("../foo"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> buildItem.resolveManagementPath(""));
        Assertions.assertThrows(IllegalArgumentException.class, () -> buildItem.resolveManagementPath(null));
    }

    @Test
    void resolvePathOfNonManagementRouteWithManagementEnabled() {
        NonApplicationRootPathBuildItem buildItem = new NonApplicationRootPathBuildItem("/app", "q", "/q");
        Assertions.assertEquals("/app/q/foo", buildItem.resolvePath("foo"));
        Assertions.assertEquals("/foo", buildItem.resolvePath("/foo"));
    }

    @Test
    void resolvePathOfManagementRouteWithManagementDisabled() {
        NonApplicationRootPathBuildItem buildItem = new NonApplicationRootPathBuildItem("/app", "q", null);
        Assertions.assertEquals("/app/q/foo", buildItem.resolveManagementPath("foo"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> buildItem.resolveManagementPath(""));
    }

    @Test
    void resolveManagementUrl() {
        NonApplicationRootPathBuildItem enabled = new NonApplicationRootPathBuildItem("/app", "q", "management");
        Assertions.assertEquals("quarkus://vertx-management/management/foo", enabled.resolveManagementUrl("foo"));
        Assertions.assertEquals("quarkus://vertx-management/foo", enabled.resolveManagementUrl("/foo"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> enabled.resolveManagementUrl(""));

        NonApplicationRootPathBuildItem disabled = new NonApplicationRootPathBuildItem("/app", "q", null);
        Assertions.assertEquals("/app/q/foo", disabled.resolveManagementUrl("foo"));
    }

    @Test
    void notFoundPageRefersToManagementInterface() {
        NonApplicationRootPathBuildItem buildItem = new NonApplicationRootPathBuildItem("/app", "q", "management");

        RouteBuildItem hidden = buildItem.routeBuilder().management().route("foo*").build();
        Assertions.assertNull(hidden.getNotFoundPageDisplayableEndpoint());

        RouteBuildItem displayed = buildItem.routeBuilder().management().route("/foo").displayOnNotFoundPage("Foo").build();
        Assertions.assertEquals("/foo", displayed.getAbsolutePath());
        Assertions.assertEquals("quarkus://vertx-management/foo",
                displayed.getNotFoundPageDisplayableEndpoint().getEndpoint());
    }

    private static ManagementInterfaceBuildTimeConfig managementConfig(boolean enabled, String rootPath) {
        return ConfigInstanceBuilder.forInterface(ManagementInterfaceBuildTimeConfig.class)
                .with(ManagementInterfaceBuildTimeConfig::enabled, enabled)
                .with(ManagementInterfaceBuildTimeConfig::rootPath, rootPath)
                .build();
    }
}
