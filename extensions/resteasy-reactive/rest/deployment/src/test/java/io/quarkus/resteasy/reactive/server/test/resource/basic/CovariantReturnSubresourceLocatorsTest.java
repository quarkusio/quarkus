package io.quarkus.resteasy.reactive.server.test.resource.basic;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;

import java.net.URI;
import java.util.function.Supplier;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.client.ClientBuilder;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriBuilder;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.quarkus.resteasy.reactive.server.test.resource.basic.resource.CovariantReturnSubresourceLocatorsRootProxy;
import io.quarkus.resteasy.reactive.server.test.resource.basic.resource.CovariantReturnSubresourceLocatorsSubProxy;
import io.quarkus.resteasy.reactive.server.test.resource.basic.resource.CovariantReturnSubresourceLocatorsSubProxyRootImpl;
import io.quarkus.resteasy.reactive.server.test.resource.basic.resource.CovariantReturnSubresourceLocatorsSubProxySubImpl;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;

/**
 * @tpSubChapter Resources
 * @tpChapter Integration tests
 * @tpTestCaseDetails Test return value of covariant with locators.
 * @tpSince RESTEasy 3.0.16
 */
@DisplayName("Covariant Return Subresource Locators Test")
public class CovariantReturnSubresourceLocatorsTest {

    @RegisterExtension
    static QuarkusExtensionTest testExtension = new QuarkusExtensionTest()
            .setArchiveProducer(new Supplier<>() {
                @Override
                public JavaArchive get() {
                    JavaArchive war = ShrinkWrap.create(JavaArchive.class);
                    war.addClasses(CovariantReturnSubresourceLocatorsRootProxy.class,
                            CovariantReturnSubresourceLocatorsSubProxy.class);
                    war.addClasses(CovariantReturnSubresourceLocatorsSubProxyRootImpl.class,
                            CovariantReturnSubresourceLocatorsSubProxySubImpl.class);
                    war.addClasses(ReadApi.class, ReadWriteApi.class, ReadSubresource.class,
                            ReadWriteSubresource.class, RootResource.class, Subresource.class);
                    war.addClasses(BaseApi.class, ChildApi.class, BaseFirstResource.class, ChildFirstResource.class);
                    return war;
                }
            });

    @TestHTTPResource
    URI uri;

    /**
     * @tpTestDetails Test basic path
     * @tpSince RESTEasy 3.0.16
     */
    @Test
    @DisplayName("Basic Test")
    public void basicTest() {
        Client client = ClientBuilder.newClient();
        Response response = client.target(UriBuilder.fromUri(uri).path("/path/sub/xyz")).request().get();
        Assertions.assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
        Assertions.assertEquals("Boo! - xyz", response.readEntity(String.class), "Wrong content of response");
        response.close();
        client.close();
    }

    @Test
    void redeclaredCovariantLocator() {
        given().get("/covariant/sub/child").then().statusCode(200).body(is("child"));
        given().contentType("text/plain").body("updated")
                .put("/covariant/sub/child").then().statusCode(200).body(is("updated"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "/base-first", "/child-first" })
    void moreSpecificLocatorWinsInDiamondHierarchy(String rootPath) {
        given().get(rootPath + "/override/child").then().statusCode(200).body(is("child"));
        given().get(rootPath + "/sub/child").then().statusCode(404);
    }

    public interface ReadApi {
        @Path("sub")
        ReadSubresource sub();
    }

    public interface ReadWriteApi extends ReadApi {
        @Override
        @Path("sub")
        ReadWriteSubresource sub();
    }

    public interface BaseApi extends ReadApi {
    }

    public interface ChildApi extends ReadApi {
        @Override
        @Path("override")
        ReadWriteSubresource sub();
    }

    public interface ReadSubresource {
        @GET
        @Path("child")
        String child();
    }

    public interface ReadWriteSubresource extends ReadSubresource {
        @PUT
        @Path("child")
        String update(String value);
    }

    @Path("covariant")
    public static class RootResource implements ReadWriteApi {
        @Override
        public ReadWriteSubresource sub() {
            return new Subresource();
        }
    }

    @Path("base-first")
    public static class BaseFirstResource implements BaseApi, ChildApi {
        @Override
        public ReadWriteSubresource sub() {
            return new Subresource();
        }
    }

    @Path("child-first")
    public static class ChildFirstResource implements ChildApi, BaseApi {
        @Override
        public ReadWriteSubresource sub() {
            return new Subresource();
        }
    }

    public static class Subresource implements ReadWriteSubresource {
        @Override
        public String child() {
            return "child";
        }

        @Override
        public String update(String value) {
            return value;
        }
    }
}
