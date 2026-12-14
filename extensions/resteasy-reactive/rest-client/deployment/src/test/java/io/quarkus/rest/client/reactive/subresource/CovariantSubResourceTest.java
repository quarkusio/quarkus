package io.quarkus.rest.client.reactive.subresource;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.rest.client.reactive.QuarkusRestClientBuilder;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;

public class CovariantSubResourceTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(Resource.class, Parent.class, Base.class, Child.class, ChildFirst.class,
                    BaseFirst.class, Root.class, Read.class, ReadWrite.class));

    @TestHTTPResource
    URI baseUri;

    @Test
    void baseFirst() {
        BaseFirst client = QuarkusRestClientBuilder.newBuilder().baseUri(baseUri).build(BaseFirst.class);
        assertThat(client.sub().get()).isEqualTo("ok");
        assertThat(client.sub().put("put")).isEqualTo("put");
        assertThat(((Parent) client).sub().get()).isEqualTo("ok");
    }

    @Test
    void childFirst() {
        ChildFirst client = QuarkusRestClientBuilder.newBuilder().baseUri(baseUri).build(ChildFirst.class);
        assertThat(client.sub().get()).isEqualTo("ok");
        assertThat(client.sub().put("put")).isEqualTo("put");
        assertThat(((Parent) client).sub().get()).isEqualTo("ok");
    }

    @Test
    void nestedLocator() {
        Root client = QuarkusRestClientBuilder.newBuilder().baseUri(baseUri).build(Root.class);
        assertThat(client.nested().sub().put("put")).isEqualTo("put");
        assertThat(((Parent) client.nested()).sub().get()).isEqualTo("ok");
    }

    @Path("/")
    public interface Root {
        @Path("test")
        BaseFirst nested();
    }

    @Path("test/child/value")
    public static class Resource {
        @GET
        public String get() {
            return "ok";
        }

        @PUT
        public String put(String param) {
            return param;
        }
    }

    public interface Parent {
        @Path("parent")
        Read sub();
    }

    public interface Base extends Parent {
    }

    public interface Child extends Parent {
        @Override
        @Path("child")
        ReadWrite sub();
    }

    @Path("test")
    public interface BaseFirst extends Base, Child {
    }

    @Path("test")
    public interface ChildFirst extends Child, Base {
    }

    public interface Read {
        @GET
        @Path("value")
        String get();
    }

    public interface ReadWrite extends Read {
        @PUT
        @Path("value")
        String put(String param);
    }
}
