package com.meteocool.ui.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MapPageTest {

    @Test
    fun `the toolbar is switched off in the query`() {
        assertEquals(
            "https://app.meteocool.com/android.html?version=4.2.1&toolbar=no",
            MapPage.withoutToolbar("https://app.meteocool.com/android.html?version=4.2.1"),
        )
    }

    @Test
    fun `an address without a query gets one`() {
        assertEquals(
            "https://app.meteocool.com/android.html?toolbar=no",
            MapPage.withoutToolbar("https://app.meteocool.com/android.html"),
        )
    }

    @Test
    fun `a flight keeps its fragment after the query`() {
        assertEquals(
            "https://h/android.html?version=4.2.1&fly=46.31,10.24&toolbar=no#meteoair",
            MapPage.withoutToolbar("https://h/android.html?version=4.2.1&fly=46.31,10.24#meteoair"),
        )
        assertEquals("https://h/android.html?toolbar=no#meteoair", MapPage.withoutToolbar("https://h/android.html#meteoair"))
    }

    @Test
    fun `any other toolbar value is replaced and the rest is kept in order`() {
        assertEquals("?a=1&b=2&toolbar=no", MapPage.withoutToolbar("?a=1&toolbar=yes&b=2"))
        assertEquals("?a=1&toolbar=no", MapPage.withoutToolbar("?a=1&toolbar=no"))
        assertEquals("?toolbar=no", MapPage.withoutToolbar("?"))
    }

    @Test
    fun `a parameter that only starts with toolbar is not the toolbar`() {
        assertEquals("?toolbars=1&toolbar=no", MapPage.withoutToolbar("?toolbars=1"))
    }

    @Test
    fun `a bare search for the loaded page keeps the toolbar off`() {
        assertEquals("?t=20261209T1405Z&latLonZ=48.1,11.5,9&toolbar=no", MapPage.withoutToolbar("?t=20261209T1405Z&latLonZ=48.1,11.5,9"))
    }

    @Test
    fun `an address that has lost the toolbar setting gets it back`() {
        assertEquals(
            "https://app.meteocool.com/android.html?layer=radar&toolbar=no",
            MapPage.restoringToolbarOff("https://app.meteocool.com/android.html?layer=radar"),
        )
        assertEquals("https://h/android.html?toolbar=no#meteoair", MapPage.restoringToolbarOff("https://h/android.html#meteoair"))
        assertEquals("https://h/android.html?toolbar=no", MapPage.restoringToolbarOff("https://h/android.html?toolbar=yes"))
    }

    @Test
    fun `an address that has the setting is left alone, which ends the reload`() {
        assertNull(MapPage.restoringToolbarOff("https://h/android.html?version=4.2.1&toolbar=no"))
        assertNull(MapPage.restoringToolbarOff("https://h/android.html?toolbar=no#meteoair"))
        assertNull(MapPage.restoringToolbarOff(MapPage.withoutToolbar("https://h/android.html?toolbar=yes")))
    }

    @Test
    fun `the map is loaded without its toolbar, unless details mode wants it`() {
        val url = "https://app.meteocool.com/android.html?version=4.2.1"
        assertEquals("$url&toolbar=no", MapPage.forMode(url, detailsMode = false))
        assertEquals(url, MapPage.forMode(url, detailsMode = true))
    }

    @Test
    fun `the toolbar is only restored when details mode is off`() {
        val lost = "https://app.meteocool.com/android.html?layer=radar"
        assertEquals("$lost&toolbar=no", MapPage.restoringToolbarOff(lost, detailsMode = false))
        assertNull(MapPage.restoringToolbarOff(lost, detailsMode = true))
        assertNull(MapPage.restoringToolbarOff("$lost&toolbar=no", detailsMode = false))
        assertNull(MapPage.restoringToolbarOff("$lost&toolbar=no", detailsMode = true))
    }

    @Test
    fun `an address that follows the mode is not loaded again, so the reload ends`() {
        val base = "https://app.meteocool.com/android.html?version=4.2.1"
        for (details in listOf(false, true)) {
            assertNull(MapPage.restoringToolbarOff(MapPage.forMode(base, details), details))
        }
    }

    @Test
    fun `a toolbar setting in the fragment does not count`() {
        assertEquals("https://h/android.html?toolbar=no#a?toolbar=no", MapPage.restoringToolbarOff("https://h/android.html#a?toolbar=no"))
    }
}
