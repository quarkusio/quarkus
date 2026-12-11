package io.quarkus.it.kotser.notnull

import jakarta.ws.rs.GET
import jakarta.ws.rs.Path
import jakarta.ws.rs.Produces
import jakarta.ws.rs.core.MediaType
import java.util.function.Function
import org.jboss.resteasy.reactive.RestQuery

/**
 * Overrides a method declared by a JDK type, which aren't part of the Jandex or bean indexes.
 *
 * (This is an unlikely edge case.)
 */
@Path("/kotlin-nullability/jdk-interface")
class KotlinJdkInterfaceNullabilityResource : Function<String, Map<String, String>> {
    @GET
    @Produces(MediaType.APPLICATION_JSON)
    override fun apply(@RestQuery name: String): Map<String, String> = mapOf("value" to name)
}
