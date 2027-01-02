package com.meteocool.ui.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MapShareTest {

    private val hosts = setOf("app.meteocool.com", "meteocool.com")
    private val link = "https://app.meteocool.com/?layer=cells3d&cell=2026100402050000012345&shared=20261006T1234Z"

    @Test
    fun `a share from a button keeps its link and title`() {
        val share = MapShare.parse("""{"url":"$link","title":"Strong storm · meteocool","x":10,"y":20.5,"width":44,"height":44}""", hosts)
        assertEquals(MapShare(link, "Strong storm · meteocool"), share)
    }

    @Test
    fun `an empty title falls back to the app's name`() {
        assertEquals("meteocool", MapShare.parse("""{"url":"$link","title":"  "}""", hosts)?.title)
        assertEquals("meteocool", MapShare.parse("""{"url":"$link"}""", hosts)?.title)
    }

    @Test
    fun `only links back to the map's own hosts are shared`() {
        assertNull(MapShare.parse("""{"url":"https://evil.example/?x","title":"t"}""", hosts))
        assertNull(MapShare.parse("""{"url":"https://app.meteocool.com.evil.example/","title":"t"}""", hosts))
        assertNull(MapShare.parse("""{"url":"$link"}""", emptySet()))
        assertNull(MapShare.parse("""{"url":"https://meteocool.com.evil.example/","title":"t"}""", hosts))
        assertNull(MapShare.parse("""{"url":"https://next.meteocool.com/","title":"t"}""", hosts))
        assertNotNull(MapShare.parse("""{"url":"https://APP.meteocool.com/","title":"t"}""", hosts))
        assertNotNull(MapShare.parse("""{"url":"https://meteocool.com/?layer=radar","title":"t"}""", hosts))
    }

    @Test
    fun `plain http is for a loopback test map only`() {
        assertNull(MapShare.parse("""{"url":"http://app.meteocool.com/","title":"t"}""", hosts))
        assertNotNull(MapShare.parse("""{"url":"http://127.0.0.1:18765/?layer=radar","title":"t"}""", setOf("127.0.0.1")))
        assertNotNull(MapShare.parse("""{"url":"http://localhost:4173/?layer=radar","title":"t"}""", setOf("localhost")))
        assertNull(MapShare.parse("""{"url":"http://10.0.2.2:4173/?layer=radar","title":"t"}""", setOf("10.0.2.2")))
    }

    @Test
    fun `anything that is not a link is refused`() {
        assertNull(MapShare.parse("""{"url":"javascript:alert(1)","title":"t"}""", hosts))
        assertNull(MapShare.parse("""{"url":42,"title":"t"}""", hosts))
        assertNull(MapShare.parse("""{"url":"https://app.meteocool.com/a b","title":"t"}""", hosts))
        assertNull(MapShare.parse("null", hosts))
        assertNull(MapShare.parse("not json", hosts))
        assertNull(MapShare.parse("[]", hosts))
    }

    @Test
    fun `a long title is cut without splitting a character`() {
        assertEquals(MapShare.MAX_TITLE_LENGTH, MapShare.parse("""{"url":"$link","title":"${"a".repeat(500)}"}""", hosts)?.title?.length)
        val title = MapShare.parse("""{"url":"$link","title":"${"🌩".repeat(300)}"}""", hosts)?.title.orEmpty()
        assertEquals(MapShare.MAX_TITLE_LENGTH, title.codePointCount(0, title.length))
        assertEquals("🌩", title.takeLast(2))
    }

    @Test
    fun `the page's answer to shareLink arrives as a JSON string`() {
        val answer = "\"{\\\"url\\\":\\\"$link\\\",\\\"title\\\":\\\"meteocool\\\"}\""
        assertEquals(MapShare(link, "meteocool"), MapShare.fromScriptResult(answer, hosts))
        // Before the map is up, and from a page without window.shareLink.
        assertNull(MapShare.fromScriptResult("\"null\"", hosts))
        // The script threw.
        assertNull(MapShare.fromScriptResult("null", hosts))
        assertNull(MapShare.fromScriptResult(null, hosts))
    }

    @Test
    fun `the view is the link without its share stamp`() {
        val share = MapShare("https://app.meteocool.com/?layer=cells3d&cell=x%2Fy&shared=20261006T1234Z&share_lang=de", "t")
        assertEquals("?layer=cells3d&cell=x%2Fy", share.viewSearch)
        assertEquals(null, MapShare("https://app.meteocool.com/?shared=20261006T1234Z", "t").viewSearch)
        assertEquals(null, MapShare("https://app.meteocool.com/", "t").viewSearch)
    }
}
