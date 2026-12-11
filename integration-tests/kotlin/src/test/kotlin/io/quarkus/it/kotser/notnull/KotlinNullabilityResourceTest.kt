package io.quarkus.it.kotser.notnull

import io.quarkus.test.junit.QuarkusTest
import io.restassured.http.ContentType.JSON
import io.restassured.module.kotlin.extensions.Given
import io.restassured.module.kotlin.extensions.Then
import io.restassured.module.kotlin.extensions.When
import org.hamcrest.CoreMatchers.endsWith
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.CoreMatchers.nullValue
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.Test

@QuarkusTest
open class KotlinNullabilityResourceTest {

    @Test
    fun testRequiredParameter() {
        // Present
        Given {
            accept(JSON)
            queryParam("name", "Quarkus")
        } When
            {
                get("/kotlin-nullability/required")
            } Then
            {
                statusCode(200)
                contentType(JSON)
                body("value", `is`("Quarkus"))
            }

        // Missing
        Given { accept(JSON) } When
            {
                get("/kotlin-nullability/required")
            } Then
            {
                statusCode(400)
                header("validation-exception", "true")
                body("violations", hasSize<Any>(1))
                body("violations[0].field", endsWith("required.name"))
                body("violations[0].message", `is`("must not be null"))
            }
    }

    @Test
    fun testNullableParameter() {
        // Present
        Given {
            accept(JSON)
            queryParam("name", "Quarkus")
        } When
            {
                get("/kotlin-nullability/nullable")
            } Then
            {
                statusCode(200)
                contentType(JSON)
                body("value", `is`("Quarkus"))
            }

        // Missing
        Given { accept(JSON) } When
            {
                get("/kotlin-nullability/nullable")
            } Then
            {
                statusCode(200)
                contentType(JSON)
                body("value", `is`("missing"))
            }
    }

    @Test
    fun testDefaultParameter() {
        // Present
        Given {
            accept(JSON)
            queryParam("name", "Quarkus")
        } When
            {
                get("/kotlin-nullability/default")
            } Then
            {
                statusCode(200)
                contentType(JSON)
                body("value", `is`("Quarkus"))
            }

        // Missing
        Given { accept(JSON) } When
            {
                get("/kotlin-nullability/default")
            } Then
            {
                statusCode(200)
                contentType(JSON)
                body("value", `is`("default"))
            }
    }

    @Test
    fun testExplicitRequiredParameter() {
        // Present
        Given {
            accept(JSON)
            queryParam("name", "Quarkus")
        } When
            {
                get("/kotlin-nullability/explicit")
            } Then
            {
                statusCode(200)
                contentType(JSON)
                body("value", `is`("Quarkus"))
            }

        // Missing
        Given { accept(JSON) } When
            {
                get("/kotlin-nullability/explicit")
            } Then
            {
                statusCode(400)
                header("validation-exception", "true")
                body("violations", hasSize<Any>(1))
                body("violations[0].field", endsWith("explicit.name"))
                body("violations[0].message", `is`("must not be null"))
            }
    }

    @Test
    fun testSuspendParameter() {
        // Present
        Given {
            accept(JSON)
            queryParam("name", "Quarkus")
        } When
            {
                get("/kotlin-nullability/suspend")
            } Then
            {
                statusCode(200)
                contentType(JSON)
                body("value", `is`("Quarkus"))
            }

        // Missing
        Given { accept(JSON) } When
            {
                get("/kotlin-nullability/suspend")
            } Then
            {
                statusCode(400)
                header("validation-exception", "true")
                body("violations", hasSize<Any>(1))
                body("violations[0].field", endsWith("suspend.name"))
                body("violations[0].message", `is`("must not be null"))
            }
    }

    @Test
    fun testInheritedParameter() {
        // Present
        Given {
            accept(JSON)
            queryParam("name", "Quarkus")
        } When
            {
                get("/kotlin-nullability/interface")
            } Then
            {
                statusCode(200)
                contentType(JSON)
                body("value", `is`("Quarkus"))
            }

        // Missing
        Given { accept(JSON) } When
            {
                get("/kotlin-nullability/interface")
            } Then
            {
                statusCode(400)
                header("validation-exception", "true")
                body("violations", hasSize<Any>(1))
                body("violations[0].field", endsWith("inherited.name"))
                body("violations[0].message", `is`("must not be null"))
            }
    }

    @Test
    fun testInheritedJavaParameter() {
        // Present
        Given {
            accept(JSON)
            queryParam("name", "Quarkus")
        } When
            {
                get("/kotlin-nullability/java-interface")
            } Then
            {
                statusCode(200)
                contentType(JSON)
                body("value", `is`("Quarkus"))
            }

        // Missing (this fails as before, we don't augment it)
        Given { accept(JSON) } When
            {
                get("/kotlin-nullability/java-interface")
            } Then
            {
                statusCode(500)
                header("validation-exception", nullValue())
            }
    }
}
