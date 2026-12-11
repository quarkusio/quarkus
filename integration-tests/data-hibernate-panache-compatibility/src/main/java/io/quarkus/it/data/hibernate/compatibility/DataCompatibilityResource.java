package io.quarkus.it.data.hibernate.compatibility;

import java.util.List;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import io.smallrye.mutiny.Uni;

@Path("/compatibility/data")
@Produces(MediaType.APPLICATION_JSON)
public class DataCompatibilityResource {
    @Inject
    DataEntity.BlockingRepository blocking;

    @Inject
    DataEntity.ReactiveRepository reactive;

    @POST
    @Path("/blocking")
    @Consumes(MediaType.TEXT_PLAIN)
    @Transactional
    public DataEntity createBlocking(String name) {
        DataEntity entity = new DataEntity();
        entity.name = name;
        blocking.persist(entity);
        entity.name = name + "-updated";
        entity.persistAndFlush();
        return entity;
    }

    @GET
    @Path("/blocking/name/{name}")
    @Transactional
    public List<DataEntity> findByNameBlocking(@PathParam("name") String name) {
        return blocking.findByName(name);
    }

    @GET
    @Path("/blocking")
    @Transactional
    public List<DataEntity> listAllBlocking() {
        return blocking.listAll();
    }

    @POST
    @Path("/reactive")
    @Consumes(MediaType.TEXT_PLAIN)
    @Transactional
    public Uni<DataEntity> createReactive(String name) {
        DataEntity entity = new DataEntity();
        entity.name = name;
        return reactive.persist(entity).replaceWith(entity);
    }

    @GET
    @Path("/reactive")
    @Transactional
    public Uni<List<DataEntity>> listAllReactive() {
        return reactive.listAll();
    }

    @GET
    @Path("/reactive/name/{name}")
    @Transactional
    public Uni<List<DataEntity>> findByNameReactive(@PathParam("name") String name) {
        return reactive.findByName(name);
    }
}
