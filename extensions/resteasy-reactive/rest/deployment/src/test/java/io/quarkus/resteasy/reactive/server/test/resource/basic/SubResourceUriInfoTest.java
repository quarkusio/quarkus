package io.quarkus.resteasy.reactive.server.test.resource.basic;

import static org.hamcrest.Matchers.equalTo;

import java.util.TreeMap;
import java.util.function.Supplier;

import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.container.ResourceContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.UriInfo;

import org.jboss.resteasy.reactive.RestPath;
import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

public class SubResourceUriInfoTest {
    @RegisterExtension
    static QuarkusExtensionTest testExtension = new QuarkusExtensionTest()
            .setArchiveProducer(new Supplier<>() {
                @Override
                public JavaArchive get() {
                    JavaArchive war = ShrinkWrap.create(JavaArchive.class);
                    war.addClasses(UsersResource.class);
                    war.addClasses(UserResource.class);
                    war.addClasses(ContactResource.class);
                    war.addClasses(ResponseHolder.class);
                    war.addClasses(ProjectsResource.class);
                    war.addClasses(TaskResource.class);
                    return war;
                }
            });

    @Test
    public void basicTest() {
        RestAssured.given()
                .get("/users/userId/contacts/contactId")
                .then()
                .statusCode(200)
                .body(equalTo("{id=[userId]}{id=[contactId, userId]}{id=[contactId, userId]}"));
    }

    @Test
    public void pathParametersKeepTheMatchedResource() {
        RestAssured.given()
                .get("/projects/projectId/tasks/taskId")
                .then()
                .statusCode(200)
                .body(equalTo("{project=[projectId], task=[taskId]} /projects/{project}/tasks/{task}"
                        + " [projects/projectId/tasks/taskId, projects/projectId, projects] [TaskResource, ProjectsResource]"));
    }

    @RequestScoped
    @Path("users")
    public static class UsersResource {

        @Inject
        ResponseHolder responseHolder;

        @Inject
        UriInfo uriInfo;

        @Inject
        ResourceContext resourceContext;

        @Path("{id}")
        public UserResource get(@RestPath String id) {
            responseHolder.setResponse(responseHolder.getResponse() + uriInfo.getPathParameters().toString());
            return resourceContext.getResource(UserResource.class);
        }
    }

    @RequestScoped
    public static class UserResource {

        @Inject
        ResponseHolder responseHolder;
        @Inject
        UriInfo uriInfo;

        @Inject
        ResourceContext resourceContext;

        @Path("contacts/{id}")
        public ContactResource get(@RestPath String id) {
            responseHolder.setResponse(responseHolder.getResponse() + uriInfo.getPathParameters().toString());
            return resourceContext.getResource(ContactResource.class);
        }
    }

    @RequestScoped
    public static class ContactResource {

        @Inject
        ResponseHolder responseHolder;

        @Inject
        UriInfo uriInfo;

        @GET
        public String getName(@RestPath String id) {
            responseHolder.setResponse(responseHolder.getResponse() + uriInfo.getPathParameters().toString());
            return responseHolder.getResponse();
        }
    }

    @RequestScoped
    public static class ResponseHolder {
        String response = "";

        public String getResponse() {
            return response;
        }

        public void setResponse(String response) {
            this.response = response;
        }
    }

    @Path("projects")
    public static class ProjectsResource {

        @Path("{project}")
        public TaskResource tasks() {
            return new TaskResource();
        }
    }

    public static class TaskResource {

        @GET
        @Path("tasks/{task}")
        public String get(@Context UriInfo uriInfo) {
            // Reading the path parameters must not change the resource that the request matched
            String pathParameters = new TreeMap<>(uriInfo.getPathParameters()).toString();
            return pathParameters + " " + uriInfo.getMatchedResourceTemplate() + " " + uriInfo.getMatchedURIs() + " "
                    + uriInfo.getMatchedResources().stream().map(r -> r.getClass().getSimpleName()).toList();
        }
    }
}
