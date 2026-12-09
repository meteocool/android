package com.meteocool.ui.map

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class SharedLinkTest {

    @Test
    fun `a shared link opens its query`() {
        assertEquals(
            "?layer=cells3d&cell=2026100612340000012345&shared=20261006T1234Z",
            SharedLink.search("https://app.meteocool.com/?layer=cells3d&cell=2026100612340000012345&shared=20261006T1234Z"),
        )
        assertEquals("?latLonZ=48.1,11.5,9", SharedLink.search("https://APP.meteocool.com/?latLonZ=48.1,11.5,9"))
        assertEquals("?layer=radar", SharedLink.search("https://next.meteocool.com/?layer=radar"))
        assertEquals("?layer=radar", SharedLink.search("https://next.meteocool.com?layer=radar"))
        assertEquals("?q=%3Cscript%3E", SharedLink.search("https://app.meteocool.com/?q=%3Cscript%3E"))
    }

    @Test
    fun `a link shared on the retired demo opens on the current deployment`() {
        assertEquals("?layer=radar", SharedLink.search("https://demo.meteocool.com?layer=radar"))
        assertEquals("fly=45.1,9.2", SharedLink.flight("https://demo.meteocool.com/meteoair?fly=45.1,9.2"))
        assertNull(SharedLink.search("https://api-demo.meteocool.com/?layer=radar"))
    }

    @Test
    fun `native tools open map links without routing to an external host`() {
        assertEquals("?point=48.1,11.5", SharedLink.search("meteocool://map?point=48.1,11.5"))
        listOf("meteocool://map", "meteocool://evil?point=1,2", "meteocool://user@map?point=1,2",
            "meteocool://map:1234?point=1,2", "meteocool://map/evil?point=1,2")
            .forEach { assertNull(it, SharedLink.search(it)) }
    }

    @Test
    fun `a link names the radar frame it opens on`() {
        assertEquals(1_791_315_000L, SharedLink.frame("?layer=radar&latLonZ=48.1,11.5,9&t=20261006T1930Z"))
        assertEquals(1_791_315_000L, SharedLink.frame("?t=20261006T1930Z"))
    }

    @Test
    fun `a link without a usable frame names none`() {
        listOf("?layer=radar", "?t=", "?t=soon", "?t=20261306T1930Z", "?xt=20261006T1930Z", "")
            .forEach { assertNull(it, SharedLink.frame(it)) }
    }

    @Test
    fun `anything else is not`() {
        listOf(
            null,
            "",
            "not a url",
            "https://app.meteocool.com/",
            "https://app.meteocool.com/?",
            "https://app.meteocool.com/android.html?layer=radar",
            "https://app.meteocool.com/post_location?x=1",
            "http://app.meteocool.com/?layer=radar",
            "https://app.meteocool.com:8443/?layer=radar",
            "https://meteocool.com/?layer=radar",
            "https://app.meteocool.com.evil.example/?layer=radar",
        ).forEach { assertNull(it, SharedLink.search(it)) }
    }

    @Test
    fun `a flight's link opens its query in meteoair mode`() {
        assertEquals(
            "fly=46.3100,10.2400&alt=FL130&spd=256kt",
            SharedLink.flight("https://app.meteocool.com/meteoair.html?fly=46.3100,10.2400&alt=FL130&spd=256kt"),
        )
        assertEquals("fly=45.1,9.2&weather=demo", SharedLink.flight("https://next.meteocool.com/meteoair?fly=45.1,9.2&weather=demo"))
        assertEquals("", SharedLink.flight("https://app.meteocool.com/meteoair.html"))
        listOf(
            null, "https://app.meteocool.com/?fly=1,2", "https://evil.example/meteoair.html?fly=1,2",
            "http://app.meteocool.com/meteoair.html?fly=1,2", "https://app.meteocool.com/x/meteoair.html",
            "https://app.meteocool.com:8443/meteoair.html",
        ).forEach { assertNull(it, SharedLink.flight(it)) }
        assertNull(SharedLink.search("https://app.meteocool.com/meteoair.html?fly=1,2"))
    }

    @Test
    fun `the script carries the search as a string literal`() {
        val search = "?a=\"</script>"
        val script = SharedLink.openScript(search)
        val literal = script.substringAfterLast("})(").substringBeforeLast(");")
        assertEquals("$search&toolbar=no", Gson().fromJson(literal, String::class.java))
        assertFalse(script, script.contains("</script>"))
    }

    @Test
    fun `in details mode the search keeps the page's toolbar`() {
        val literal = SharedLink.openScript("?a=b", detailsMode = true).substringAfterLast("})(").substringBeforeLast(");")
        assertEquals("?a=b", Gson().fromJson(literal, String::class.java))
    }
}
