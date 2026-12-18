package io.quarkus.it.data.hibernate.compatibility;

import java.util.List;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import io.smallrye.mutiny.Uni;

@Path("/compatibility/panache")
@Produces(MediaType.APPLICATION_JSON)
public class PanacheCompatibilityResource {
    @Inject
    PanacheEntity.BlockingRepository blocking;

    @Inject
    PanacheEntity.ReactiveRepository reactive;

    @POST
    @Path("/blocking")
    @Consumes(MediaType.TEXT_PLAIN)
    @Transactional
    public PanacheEntity createBlocking(String name) {
        PanacheEntity entity = new PanacheEntity();
        entity.name = name;
        blocking.persist(entity);
        entity.name = name + "-updated";
        entity.persistAndFlush();
        return entity;
    }

    @GET
    @Path("/blocking/name/{name}")
    @Transactional
    public List<PanacheEntity> findByNameBlocking(@PathParam("name") String name) {
        return blocking.list("name", name);
    }

    @GET
    @Path("/blocking")
    @Transactional
    public List<PanacheEntity> listAllBlocking() {
        return blocking.listAll();
    }

    @DELETE
    @Transactional
    public void deleteAll() {
        blocking.deleteAll();
    }

    @POST
    @Path("/reactive")
    @Consumes(MediaType.TEXT_PLAIN)
    @Transactional
    public Uni<PanacheEntity> createReactive(String name) {
        PanacheEntity entity = new PanacheEntity();
        entity.name = name;
        return reactive.persist(entity).replaceWith(entity);
    }

    @GET
    @Path("/reactive")
    @Transactional
    public Uni<List<PanacheEntity>> listAllReactive() {
        return reactive.listAll();
    }

    @GET
    @Path("/reactive/name/{name}")
    @Transactional
    public Uni<List<PanacheEntity>> findByNameReactive(@PathParam("name") String name) {
        return reactive.list("name", name);
    }
}
