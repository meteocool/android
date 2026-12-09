package com.meteocool.ui.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadarProductTest {

    @Test
    fun `the products are core's, in the order its picker lists them`() {
        assertEquals(
            listOf(
                "hx", "merged", "dmax", "colmax", "echotop18", "echotop45", "echotop50", "vil",
                "cappi2km", "cappi3km", "cappi5km", "cappi8km",
            ),
            RadarProduct.entries.map { it.setting },
        )
    }

    @Test
    fun `the groups are core's kinds of picture, each in one run`() {
        val groups = RadarProduct.entries.map { it.group }
        assertEquals(listOf(0, 0, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3), groups)
    }

    @Test
    fun `switching sets the page's radarProduct setting`() {
        assertEquals(mapOf("radarProduct" to "echotop45"), RadarProduct.ECHOTOP45.settings())
    }

    @Test
    fun `the page's answer is the product it draws`() {
        assertEquals(RadarProduct.VIL, RadarProduct.fromScriptResult("\"vil\""))
        assertEquals(RadarProduct.HX, RadarProduct.fromScriptResult("\"hx\""))
    }

    @Test
    fun `the retired height is read as the one that replaced it`() {
        assertEquals(RadarProduct.CAPPI2KM, RadarProduct.fromScriptResult("\"cappi1km\""))
    }

    @Test
    fun `a product the app does not know is no answer, not the default`() {
        assertNull(RadarProduct.fromScriptResult("\"cappi12km\""))
    }

    @Test
    fun `no settings API, no answer and nonsense give nothing`() {
        assertNull(RadarProduct.fromScriptResult("null"))
        assertNull(RadarProduct.fromScriptResult(null))
        assertNull(RadarProduct.fromScriptResult(""))
        assertNull(RadarProduct.fromScriptResult("[\"hx\"]"))
        assertNull(RadarProduct.fromScriptResult("{not json"))
        assertNull(RadarProduct.fromScriptResult("3"))
        assertNull(RadarProduct.fromScriptResult("""{"radarProduct":"hx"}"""))
    }

    @Test
    fun `the read script asks the page's setting, not its storage`() {
        assertTrue(RadarProduct.READ_SCRIPT.contains("s.getString(\"radarProduct\",\"hx\")"))
        assertFalse(RadarProduct.READ_SCRIPT.contains("localStorage"))
    }
}
