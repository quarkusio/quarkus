package io.quarkus.it.kotser.notnull

import jakarta.ws.rs.GET
import jakarta.ws.rs.Path
import jakarta.ws.rs.Produces
import jakarta.ws.rs.core.MediaType
import org.jboss.resteasy.reactive.RestQuery

interface KotlinGenericNullabilityInterface<T> {
    fun inheritedFromGeneric(name: T): Map<String, String>
}

@Path("/kotlin-nullability/generic-interface")
class KotlinGenericNullabilityResource : KotlinGenericNullabilityInterface<String> {
    @GET
    @Produces(MediaType.APPLICATION_JSON)
    override fun inheritedFromGeneric(@RestQuery name: String): Map<String, String> =
        mapOf("value" to name)
}
