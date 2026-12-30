package io.quarkus.hibernate.reactive.panache.kotlin.runtime

import io.quarkus.hibernate.reactive.panache.kotlin.PanacheEntity
import io.quarkus.hibernate.reactive.panache.kotlin._PanacheEntity
import jakarta.data.metamodel.StaticMetamodel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

class JakartaDataMetamodelTest {
    @Test
    fun providesMetamodelForApplicationSubclasses() {
        assertEquals(
            PanacheEntity::class.java,
            _PanacheEntity::class.java.getAnnotation(StaticMetamodel::class.java).value.java,
        )
        assertEquals("id", _PanacheEntity.ID)
        assertNotNull(_PanacheEntity.id)
    }
}
