package com.meteocool.ui.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageInsetsTest {

    @Test
    fun `screen pixels become the page's CSS pixels at the screen's density`() {
        assertEquals("24.0", PageInsets.cssPx(63, 2.625f))
        assertEquals("52.4", PageInsets.cssPx(131, 2.5f))
        assertEquals("0.0", PageInsets.cssPx(0, 2.625f))
    }

    @Test
    fun `a negative inset or a nonsense density is no inset`() {
        assertEquals("0.0", PageInsets.cssPx(-10, 2.625f))
        assertEquals("0.0", PageInsets.cssPx(63, 0f))
        assertEquals("0.0", PageInsets.cssPx(63, Float.NaN))
    }

    @Test
    fun `the script sets each side's variable, never below the WebView's own safe area`() {
        val script = PageInsets.script(top = 63, left = 0, right = 21, density = 2.625f)
        assertTrue(
            script,
            script.contains(
                "e.textContent=':root:root{" +
                    "--mc-safe-top:max(env(safe-area-inset-top, 0px), 24.0px);" +
                    "--mc-safe-left:max(env(safe-area-inset-left, 0px), 0.0px);" +
                    "--mc-safe-right:max(env(safe-area-inset-right, 0px), 8.0px);" +
                    "}';",
            ),
        )
    }

    @Test
    fun `the script reuses its own style element rather than adding one per call`() {
        val script = PageInsets.script(top = 63, left = 0, right = 0, density = 2.625f)
        assertTrue(script, script.contains("document.getElementById('${PageInsets.STYLE_ID}')"))
        assertTrue(script, script.contains("if(!e){"))
    }

    @Test
    fun `the bottom is left to the page`() {
        val script = PageInsets.script(top = 63, left = 0, right = 0, density = 2.625f)
        assertTrue(script, "--mc-safe-bottom" !in script)
    }
}
