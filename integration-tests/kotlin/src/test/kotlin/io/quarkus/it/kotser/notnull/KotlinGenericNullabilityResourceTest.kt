package io.quarkus.it.kotser.notnull

import io.quarkus.test.junit.QuarkusTest
import io.restassured.http.ContentType.JSON
import io.restassured.module.kotlin.extensions.Given
import io.restassured.module.kotlin.extensions.Then
import io.restassured.module.kotlin.extensions.When
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.CoreMatchers.nullValue
import org.junit.jupiter.api.Test

@QuarkusTest
open class KotlinGenericNullabilityResourceTest {
    @Test
    fun testKotlinInheritsFromGenericParameter() {
        // Present
        Given {
            accept(JSON)
            queryParam("name", "Quarkus")
        } When
            {
                get("/kotlin-nullability/generic-interface")
            } Then
            {
                statusCode(200)
                contentType(JSON)
                body("value", `is`("Quarkus"))
            }

        // Missing (we can't safely annotate this.)
        Given { accept(JSON) } When
            {
                get("/kotlin-nullability/generic-interface")
            } Then
            {
                statusCode(500)
                header("validation-exception", nullValue())
            }
    }
}
