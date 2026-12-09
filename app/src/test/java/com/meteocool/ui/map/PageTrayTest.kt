package com.meteocool.ui.map

import org.junit.Assert.assertEquals
import org.junit.Test

class PageTrayTest {

    @Test
    fun `the tray's height is the page's CSS pixels at the screen's density`() {
        assertEquals(420, PageTray.heightPx("168", 2.5f))
        assertEquals(168, PageTray.heightPx("168", 1f))
    }

    @Test
    fun `no tray, no answer and nonsense are no height`() {
        assertEquals(0, PageTray.heightPx("0", 2.5f))
        assertEquals(0, PageTray.heightPx("null", 2.5f))
        assertEquals(0, PageTray.heightPx(null, 2.5f))
        assertEquals(0, PageTray.heightPx("-12", 2.5f))
        assertEquals(0, PageTray.heightPx("\"NaN\"", 2.5f))
    }

    @Test
    fun `a tray taller than any the page draws is capped`() {
        assertEquals(1500, PageTray.heightPx("5000", 2.5f))
    }
}
