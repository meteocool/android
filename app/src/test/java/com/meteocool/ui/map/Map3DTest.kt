package com.meteocool.ui.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Map3DTest {
    @Test
    fun `a flat map is remembered, the 3D map keeps the one before`() {
        assertEquals("radar", Map3D.remember(null, "radar"))
        assertEquals("cappi", Map3D.remember("radar", "cappi"))
        assertEquals("cappi", Map3D.remember("cappi", Map3D.MAP))
        assertNull(Map3D.remember(null, Map3D.MAP))
        assertEquals("radar", Map3D.remember("radar", ""))
    }

    @Test
    fun `back leads to the remembered map`() {
        val script = Map3D.backScript("meteoair")
        assertTrue(script, script.contains("lm.getCapability(\"meteoair\") ? \"meteoair\" : \"radar\""))
        assertTrue(script, script.contains("lm.setTarget(target, \"map\")"))
    }

    @Test
    fun `back leads to the radar when no flat map was seen`() {
        for (previous in listOf(null, "", Map3D.MAP)) {
            val script = Map3D.backScript(previous)
            assertTrue(script, script.contains("lm.getCapability(\"radar\")"))
            assertFalse(script, script.contains(Map3D.MAP))
        }
    }

    @Test
    fun `a map name cannot break out of the script`() {
        val script = Map3D.backScript("a\"); alert(1); (\"")
        assertFalse(script, script.contains("(\"a\"); alert"))
        assertTrue(script, script.contains("\\\""))
    }
}
