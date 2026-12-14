package com.meteocool.preferences

import com.google.gson.annotations.SerializedName
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Modifier

/** The release build renames classes and fields, so nothing may look ours up by the name in the source. */
class ReleaseNamesTest {

    @Test
    fun `a licence keeps the names its json file uses`() {
        val names = Licence::class.java.declaredFields
            .filterNot { it.isSynthetic || Modifier.isStatic(it.modifiers) }
            .map { it.getAnnotation(SerializedName::class.java)?.value }
        assertEquals(setOf("name", "licence", "text"), names.toSet())
    }
}
