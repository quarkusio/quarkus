package io.quarkus.it.kotser.notnull

import jakarta.validation.constraints.NotNull
import jakarta.ws.rs.DefaultValue
import jakarta.ws.rs.GET
import jakarta.ws.rs.Path
import jakarta.ws.rs.Produces
import jakarta.ws.rs.core.MediaType
import org.jboss.resteasy.reactive.RestQuery

interface KotlinNullabilityEndpoint {
    @GET
    @Path("interface")
    @Produces(MediaType.APPLICATION_JSON)
    fun inherited(@RestQuery name: String): Map<String, String>
}

/**
 * Kotlin resource parameters should correctly handle non-nullable types.
 *
 * `T?` -> null is permitted
 *
 * `T` -> the generated `@NotNull` should be respected by Hibernate.
 */
@Path("/kotlin-nullability")
@Produces(MediaType.APPLICATION_JSON)
class KotlinNullabilityResource : KotlinNullabilityEndpoint, JavaNullabilityInterface {

    /** Must not be null. */
    @GET
    @Path("/required")
    fun required(@RestQuery name: String): Map<String, String> = mapOf("value" to name)

    /** Permits null. */
    @GET
    @Path("/nullable")
    fun nullable(@RestQuery name: String?): Map<String, String> {
        val value = name ?: "missing"
        return mapOf("value" to value)
    }

    /** Permits null. */
    @GET
    @Path("/default")
    fun default(@DefaultValue("default") @RestQuery name: String): Map<String, String> =
        mapOf("value" to name)

    /** Must not be null. */
    @GET
    @Path("/explicit")
    fun explicit(@RestQuery @NotNull name: String): Map<String, String> = mapOf("value" to name)

    /** Must not be null. */
    @GET
    @Path("/suspend")
    suspend fun suspend(@RestQuery name: String): Map<String, String> = mapOf("value" to name)

    /** Must not be null. */
    override fun inherited(name: String): Map<String, String> = mapOf("value" to name)

    /** Permits null (platform type). */
    @GET
    @Path("java-interface")
    override fun inheritedFromJava(@RestQuery name: String): Map<String?, String?> =
        mapOf("value" to name)
}
