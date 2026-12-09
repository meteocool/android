package com.meteocool.ui.map

import org.junit.Assert.assertEquals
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
}
