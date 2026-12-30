package org.jboss.resteasy.reactive.common.jaxrs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.Map;

import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.UriBuilder;

import org.junit.jupiter.api.Test;

public class UriBuilderImplTest {

    @Path("/resource")
    public static class SampleResource {

        @Path("/get")
        public String getIt() {
            return null;
        }

        public String noPath() {
            return null;
        }

        @Path("/dup")
        public String duplicate() {
            return null;
        }

        @Path("/dup2")
        public String duplicate(String arg) {
            return null;
        }
    }

    @Test
    void resolvesMethodAnnotatedWithPath() {
        assertEquals("/get", new UriBuilderImpl().path(SampleResource.class, "getIt").toTemplate());
    }

    @Test
    void repeatedCallsAreConsistent() {
        assertEquals("/get", new UriBuilderImpl().path(SampleResource.class, "getIt").toTemplate());
        assertEquals("/get", new UriBuilderImpl().path(SampleResource.class, "getIt").toTemplate());
    }

    @Test
    void throwsWhenNoMethodAnnotatedWithPath() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> new UriBuilderImpl().path(SampleResource.class, "noPath"));
        assertTrue(ex.getMessage().contains("No public method annotated with @Path"));
    }

    @Test
    void throwsWhenTwoMethodsWithSameNameAnnotatedWithPath() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> new UriBuilderImpl().path(SampleResource.class, "duplicate"));
        assertTrue(ex.getMessage().contains("Two methods with the same path"));
    }

    @Test
    void throwsWhenMethodDoesNotExist() {
        assertThrows(IllegalArgumentException.class,
                () -> new UriBuilderImpl().path(SampleResource.class, "missing"));
    }

    @Test
    void throwsOnNullArguments() {
        assertThrows(IllegalArgumentException.class, () -> new UriBuilderImpl().path((Class) null, "x"));
        assertThrows(IllegalArgumentException.class, () -> new UriBuilderImpl().path(SampleResource.class, (String) null));
    }

    @Test
    void usesRecordedPathWhenRegistryHasEntry() {
        try {
            // a value different from the reflectively resolved "/get" proves the registry is consulted first
            ResourceMethodPathRegistry.setResourceMethodPaths(
                    Map.of(SampleResource.class.getName(), Map.of("getIt", "/recorded")));
            assertEquals("/recorded", new UriBuilderImpl().path(SampleResource.class, "getIt").toTemplate());
        } finally {
            ResourceMethodPathRegistry.clear();
        }
    }

    @Test
    void fallsBackToReflectionWhenRegistryHasNoEntryForClass() {
        try {
            ResourceMethodPathRegistry.setResourceMethodPaths(Map.of("some.other.Class", Map.of("x", "/y")));
            assertEquals("/get", new UriBuilderImpl().path(SampleResource.class, "getIt").toTemplate());
        } finally {
            ResourceMethodPathRegistry.clear();
        }
    }

    @Test
    void clearRevertsToReflection() {
        ResourceMethodPathRegistry.setResourceMethodPaths(
                Map.of(SampleResource.class.getName(), Map.of("getIt", "/recorded")));
        ResourceMethodPathRegistry.clear();
        assertEquals("/get", new UriBuilderImpl().path(SampleResource.class, "getIt").toTemplate());
    }

    @Test
    void resolvesTemplatesWhenRegexContainsQuestionMark() {
        assertEquals("http://localhost:8080/test/abc/1234.png",
                new UriBuilderImpl().uriTemplate("http://localhost:8080")
                        .path("test/{token}/{checksum}{extension:(\\.png)?}")
                        .resolveTemplate("token", "abc")
                        .resolveTemplate("checksum", 1234)
                        .resolveTemplate("extension", ".png")
                        .build().toString());
    }

    @Test
    void resolvesTemplatesWhenRegexContainsHash() {
        assertEquals("http://localhost:8080/abc/c%23",
                new UriBuilderImpl().uriTemplate("http://localhost:8080")
                        .path("{token}/{language:[a-z]{1,2}#?}")
                        .resolveTemplate("token", "abc")
                        .resolveTemplate("language", "c#")
                        .build().toString());
    }

    @Test
    void findsQueryAndFragmentAfterRegexWithTheirDelimiters() {
        UriBuilder builder = new UriBuilderImpl()
                .uriTemplate("http://localhost:8080/{name}{extension:(\\.png|#)?}?size={size:\\d+?}#{anchor}");
        assertEquals("http://localhost:8080/logo.png?size=10#top", builder.build("logo", ".png", 10, "top").toString());
        assertEquals("http://localhost:8080/logo.png#top", builder.replaceQuery(null).build("logo", ".png", "top").toString());
    }

    @Test
    void keepsRegexesOfUnresolvedTemplates() {
        String template = "http://{host:a?b}/{extension:(\\.png)?}?size={size:\\d+?}#{anchor:#?top}";
        assertEquals(template, new UriBuilderImpl().uriTemplate(template).toTemplate());
    }

    @Test
    void bracesThatAreNotATemplateParameterDoNotHideTheFragment() {
        URI uri = new UriBuilderImpl().uriTemplate("http://localhost:8080/search?filter={\"a\":\"b?c\"#top}").build();
        assertEquals("/search", uri.getPath());
        assertEquals("filter={\"a\":\"b?c\"", uri.getQuery());
        assertEquals("top}", uri.getFragment());
    }
}
