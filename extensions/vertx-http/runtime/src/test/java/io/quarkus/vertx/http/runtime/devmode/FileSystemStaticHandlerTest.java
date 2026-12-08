package io.quarkus.vertx.http.runtime.devmode;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServer;
import io.vertx.ext.web.Router;

class FileSystemStaticHandlerTest {

    @TempDir
    Path tempDir;

    private Vertx vertx;
    private HttpServer server;
    private HttpClient client;
    private FileSystemStaticHandler handler;
    private Path secret;

    @BeforeEach
    void startServer() throws Exception {
        Path webRoot = Files.createDirectories(tempDir.resolve("webroot"));
        Files.writeString(webRoot.resolve("index.html"), "index");
        Files.createDirectories(webRoot.resolve("css"));
        Files.writeString(webRoot.resolve("css/main.css"), "css");
        secret = Files.writeString(tempDir.resolve("secret.txt"), "secret");

        handler = new FileSystemStaticHandler(
                List.of(new FileSystemStaticHandler.StaticWebRootConfiguration(webRoot.toString(), "")));

        vertx = Vertx.vertx();
        Router router = Router.router(vertx);
        router.route("/ui/*").handler(handler);
        server = await(vertx.createHttpServer().requestHandler(router).listen(0));
        client = vertx.createHttpClient();
    }

    @AfterEach
    void stopServer() throws Exception {
        handler.close();
        await(client.close());
        await(server.close());
        await(vertx.close());
    }

    @Test
    void servesFilesUnderTheWebRoot() throws Exception {
        assertResponse("/ui/index.html", 200, "index");
        assertResponse("/ui/css/main.css", 200, "css");
        assertResponse("/ui//css//main.css", 200, "css");
        assertResponse("/ui/missing.html", 404, null);
    }

    @Test
    void doesNotServeFilesOutsideTheWebRoot() throws Exception {
        String absoluteSecret = secret.toAbsolutePath().toString().replace('\\', '/');

        assertNotFound("/ui/../secret.txt");
        assertNotFound("/ui/%2E%2E/secret.txt");
        assertNotFound("/ui/..%2Fsecret.txt");
        assertNotFound("/ui/..%5Csecret.txt");
        assertNotFound("/ui/css/..%2F..%2Fsecret.txt");
        // absolute paths, including Windows drives, must never replace the web root
        assertNotFound("/ui/" + absoluteSecret);
        assertNotFound("/ui//" + absoluteSecret);
        assertNotFound("/ui/%2F%2F" + absoluteSecret.replace("/", "%2F"));
        assertNotFound("/ui/C:/Windows/win.ini");
        assertNotFound("/ui/C:%5CWindows%5Cwin.ini");
        assertNotFound("/ui/index.html::$DATA");
    }

    @Test
    void toRelativePath() {
        assertThat(FileSystemStaticHandler.toRelativePath("/index.html")).isEqualTo("index.html");
        assertThat(FileSystemStaticHandler.toRelativePath("/css/./main.css")).isEqualTo("css/./main.css");
        assertThat(FileSystemStaticHandler.toRelativePath("/..foo")).isEqualTo("..foo");
        assertThat(FileSystemStaticHandler.toRelativePath("/")).isEmpty();

        assertThat(FileSystemStaticHandler.toRelativePath("/..")).isNull();
        assertThat(FileSystemStaticHandler.toRelativePath("/../secret.txt")).isNull();
        assertThat(FileSystemStaticHandler.toRelativePath("/css/../../secret.txt")).isNull();
        assertThat(FileSystemStaticHandler.toRelativePath("/css/../index.html")).isNull();
        assertThat(FileSystemStaticHandler.toRelativePath("//" + secret.toAbsolutePath())).isNull();
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void toRelativePathWindows() {
        assertThat(FileSystemStaticHandler.toRelativePath("/C:/Windows/win.ini")).isNull();
        assertThat(FileSystemStaticHandler.toRelativePath("C:/Windows/win.ini")).isNull();
        assertThat(FileSystemStaticHandler.toRelativePath("/C:win.ini")).isNull();
        assertThat(FileSystemStaticHandler.toRelativePath("/" + secret.toAbsolutePath())).isNull();
        assertThat(FileSystemStaticHandler.toRelativePath("\\\\server\\share\\file")).isNull();
        assertThat(FileSystemStaticHandler.toRelativePath("\\Windows\\win.ini")).isNull();
        assertThat(FileSystemStaticHandler.toRelativePath("/index.html::$DATA")).isNull();
    }

    @Test
    void resolveUnderDirectoryRoot() {
        Path root = tempDir.resolve("webroot");
        assertThat(FileSystemStaticHandler.resolveUnderRoot(root, "index.html")).isEqualTo(root.resolve("index.html"));
        assertThat(FileSystemStaticHandler.resolveUnderRoot(root, "css/./main.css")).isEqualTo(root.resolve("css/main.css"));
        assertThat(FileSystemStaticHandler.resolveUnderRoot(root, "")).isEqualTo(root);
        assertThat(FileSystemStaticHandler.resolveUnderRoot(root, "..foo")).isEqualTo(root.resolve("..foo"));
        // not valid relative paths but the root containment check still applies
        assertThat(FileSystemStaticHandler.resolveUnderRoot(root, "../secret.txt")).isNull();
        assertThat(FileSystemStaticHandler.resolveUnderRoot(root, secret.toAbsolutePath().toString())).isNull();
    }

    @Test
    void resolveUnderJarRoot() throws IOException {
        Path jar = tempDir.resolve("test.jar");
        try (FileSystem fs = FileSystems.newFileSystem(URI.create("jar:" + jar.toUri()), Map.of("create", "true"))) {
            Path root = fs.getPath("META-INF/resources/webjars/test");
            assertThat(FileSystemStaticHandler.resolveUnderRoot(root, "index.html"))
                    .isEqualTo(fs.getPath("/META-INF/resources/webjars/test/index.html"));
            assertThat(FileSystemStaticHandler.resolveUnderRoot(root, "../../../../MANIFEST.MF")).isNull();
            assertThat(FileSystemStaticHandler.resolveUnderRoot(root, "/MANIFEST.MF")).isNull();

            // the root of the jar: nothing can be located outside of it
            Path emptyRoot = fs.getPath("");
            assertThat(FileSystemStaticHandler.resolveUnderRoot(emptyRoot, "index.html")).isEqualTo(fs.getPath("/index.html"));
            assertThat(FileSystemStaticHandler.resolveUnderRoot(emptyRoot, "META-INF/MANIFEST.MF"))
                    .isEqualTo(fs.getPath("/META-INF/MANIFEST.MF"));
        }
    }

    private void assertNotFound(String uri) throws Exception {
        HttpClientResponse response = request(uri);
        assertThat(response.statusCode()).as(uri).isEqualTo(404);
        assertThat(await(response.body()).toString(StandardCharsets.UTF_8)).as(uri).doesNotContain("secret");
    }

    private void assertResponse(String uri, int status, String body) throws Exception {
        HttpClientResponse response = request(uri);
        assertThat(response.statusCode()).as(uri).isEqualTo(status);
        String content = await(response.body()).toString(StandardCharsets.UTF_8);
        if (body != null) {
            assertThat(content).as(uri).isEqualTo(body);
        }
    }

    private HttpClientResponse request(String uri) throws Exception {
        return await(client.request(HttpMethod.GET, server.actualPort(), "localhost", uri)
                .compose(request -> request.send()));
    }

    private static <T> T await(Future<T> future) throws Exception {
        return future.toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }
}
