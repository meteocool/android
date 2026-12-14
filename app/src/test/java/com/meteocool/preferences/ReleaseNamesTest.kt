package com.meteocool.preferences

import com.google.gson.annotations.SerializedName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The release build renames classes and fields, so nothing may look ours up by the name in the source. */
class ReleaseNamesTest {

    @Test
    fun `no xml resource names a fragment of ours`() {
        val files = File("src/main/res/xml").listFiles().orEmpty()
        assertTrue(files.any { it.name == "root_preferences.xml" })
        val named = files.filter { Regex("""\w+:fragment\s*=""").containsMatchIn(it.readText()) }
        assertEquals(emptyList<String>(), named.map { it.name })
    }

    @Test
    fun `every sub page is a row of the settings`() {
        val rows = File("src/main/res/xml/root_preferences.xml").readText()
        SettingsFragment.SUB_PAGES.forEach { (key, page) ->
            assertTrue(key, rows.contains("app:key=\"$key\""))
            Class.forName(page)
        }
    }

    @Test
    fun `a licence keeps the names its json file uses`() {
        val names = LicencesFragment.Licence::class.java.declaredFields
            .filterNot { it.isSynthetic }
            .map { it.getAnnotation(SerializedName::class.java)?.value }
        assertEquals(setOf("name", "licence", "text"), names.toSet())
    }
}
