package org.jboss.resteasy.reactive.server.vertx.test.simple;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import java.io.IOException;
import java.net.URI;
import java.util.List;

import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.Encoded;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.PreMatching;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.UriInfo;
import jakarta.ws.rs.ext.Provider;

import org.jboss.resteasy.reactive.RestQuery;
import org.jboss.resteasy.reactive.server.vertx.test.framework.ResteasyReactiveUnitTest;
import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

public class EncodedQueryParamTest {

    @RegisterExtension
    static ResteasyReactiveUnitTest test = new ResteasyReactiveUnitTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(Resource.class, RewriteQueryFilter.class));

    @Test
    public void singleValueIsReturnedAsSent() {
        assertGet("/encoded/single?v=a,b", "a,b");
        assertGet("/encoded/single?v=a%2Cb", "a%2Cb");
        assertGet("/encoded/single?v=a!b", "a!b");
    }

    @Test
    public void repeatedValuesAreReturnedAsSent() {
        assertGet("/encoded/list?v=a%2Cb&v=c,d&other=x", "[a%2Cb, c,d]");
    }

    @Test
    public void restQueryIsReturnedAsSent() {
        assertGet("/encoded/rest-single?v=a%2Cb", "a%2Cb");
        assertGet("/encoded/rest-list?v=a%2Cb&v=c,d", "[a%2Cb, c,d]");
    }

    @Test
    public void beanParamFieldsAreReturnedAsSent() {
        assertGet("/encoded/bean?v=a%2Cb&w=c%2Cd&l=e%2Cf&l=g,h", "a%2Cb|c,d|[e%2Cf, g,h]");
    }

    @Test
    public void recordBeanParamIsReturnedAsSent() {
        assertGet("/encoded/record?v=a,b&w=c%2Cd", "a,b|c,d");
    }

    @Test
    public void notEncodedValueIsStillDecoded() {
        assertGet("/encoded/plain?v=a%2Cb", "a,b");
    }

    @Test
    public void valueIsReadFromTheUriSetByAPreMatchingFilter() {
        assertGet("/encoded/rewrite?v=original,value", "new,value%2Cx");
    }

    @Test
    public void noValueWhenAPreMatchingFilterSetsAUriWithoutQuery() {
        given().urlEncodingEnabled(false).get("/encoded/rewrite-without-query?v=original,value")
                .then().statusCode(204);
    }

    @Test
    public void uriInfoNotDecodedParametersAreReturnedAsSent() {
        // names are matched ignoring case, in both views
        assertGet("/encoded/uriinfo?v=a%2Cb&V=c,d&w=e", "[a%2Cb, c,d]|[a,b, c,d]");
    }

    @Test
    public void uriInfoNotDecodedParametersFollowAPreMatchingFilter() {
        assertGet("/encoded/rewrite-uriinfo?v=original,value", "[new,value%2Cx]|[new,value,x]");
    }

    private void assertGet(String uri, String expected) {
        given().urlEncodingEnabled(false).get(uri)
                .then().statusCode(200).body(equalTo(expected));
    }

    @Path("encoded")
    public static class Resource {

        @GET
        @Path("single")
        public String single(@Encoded @QueryParam("v") String v) {
            return v;
        }

        @GET
        @Path("list")
        public String list(@Encoded @QueryParam("v") List<String> v) {
            return v.toString();
        }

        @GET
        @Path("rest-single")
        public String restSingle(@Encoded @RestQuery("v") String v) {
            return v;
        }

        @GET
        @Path("rest-list")
        public String restList(@Encoded @RestQuery("v") List<String> v) {
            return v.toString();
        }

        @GET
        @Path("bean")
        public String bean(@BeanParam Bean bean) {
            return bean.v + "|" + bean.w + "|" + bean.l;
        }

        @GET
        @Path("record")
        public String record(@BeanParam RecordBean bean) {
            return bean.v() + "|" + bean.w();
        }

        @GET
        @Path("plain")
        public String plain(@QueryParam("v") String v) {
            return v;
        }

        @GET
        @Path("uriinfo")
        public String uriInfo(@Context UriInfo uriInfo) {
            return uriInfo.getQueryParameters(false).get("v") + "|" + uriInfo.getQueryParameters(true).get("v");
        }
    }

    public static class Bean {

        @Encoded
        @QueryParam("v")
        String v;

        // not encoded, to check that the two kinds are not mixed up
        @QueryParam("w")
        String w;

        @Encoded
        @QueryParam("l")
        List<String> l;
    }

    public record RecordBean(@Encoded @QueryParam("v") String v, @QueryParam("w") String w) {
    }

    @Provider
    @PreMatching
    public static class RewriteQueryFilter implements ContainerRequestFilter {

        @Override
        public void filter(ContainerRequestContext requestContext) throws IOException {
            if (requestContext.getUriInfo().getPath().endsWith("/rewrite")) {
                requestContext.setRequestUri(URI.create("/encoded/single?v=new,value%2Cx"));
            } else if (requestContext.getUriInfo().getPath().endsWith("/rewrite-uriinfo")) {
                requestContext.setRequestUri(URI.create("/encoded/uriinfo?v=new,value%2Cx"));
            } else if (requestContext.getUriInfo().getPath().endsWith("/rewrite-without-query")) {
                requestContext.setRequestUri(URI.create("/encoded/single"));
            }
        }
    }
}
