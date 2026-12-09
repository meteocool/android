package com.meteocool.ui.map

import com.meteocool.ui.map.ForecastPlayback.Command
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadarArchiveTest {
    /** What `/v3/archive` answered on 2026-12-09. */
    private val coverage = RadarArchive.Coverage(1_795_413_600L, 1_796_855_400L)

    @Test
    fun `coverage is read from the archive's answer`() {
        assertEquals(
            coverage,
            RadarArchive.parseCoverage("""{"since":1795413600,"until":1796855400,"step_seconds":300,"volumes_since":1795411800}"""),
        )
    }

    @Test
    fun `an answer without both ends, or not json at all, is no coverage`() {
        assertNull(RadarArchive.parseCoverage("""{"since":1795413600}"""))
        assertNull(RadarArchive.parseCoverage("""{"since":"yesterday","until":1796855400}"""))
        assertNull(RadarArchive.parseCoverage("""{"since":1796855400,"until":1795413600}"""))
        assertNull(RadarArchive.parseCoverage("<html>"))
        assertNull(RadarArchive.parseCoverage("[]"))
        assertNull(RadarArchive.parseCoverage(null))
    }

    @Test
    fun `a window reaches an hour and a half either side of the picked moment, on the grid`() {
        val picked = 1_796_088_800L // 2026-12-01 01:33:20 UTC
        val window = RadarArchive.window(picked, coverage)!!
        assertEquals(1_796_088_600L, window.anchor)
        assertEquals(window.anchor - 5400, window.start)
        assertEquals(window.anchor + 5400, window.end)
        assertEquals(37, window.steps.size)
        assertEquals(18, window.anchorIndex)
        assertEquals(window.anchor, window.steps[window.anchorIndex])
    }

    @Test
    fun `a window near either end of the archive stops there`() {
        val newest = RadarArchive.window(coverage.until + 3600, coverage)!!
        assertEquals(coverage.until, newest.anchor)
        assertEquals(coverage.until, newest.end)
        assertEquals(newest.steps.lastIndex, newest.anchorIndex)

        val oldest = RadarArchive.window(coverage.since + 600, coverage)!!
        assertEquals(coverage.since, oldest.start)
        assertEquals(2, oldest.anchorIndex)
    }

    @Test
    fun `an archive of one step has no window`() {
        assertNull(RadarArchive.window(1_795_413_600L, RadarArchive.Coverage(1_795_413_600L, 1_795_413_600L)))
    }

    @Test
    fun `times are spelled as the page's links spell them`() {
        assertEquals("20261201T0130Z", RadarArchive.frameLink(1_796_088_600L))
    }

    @Test
    fun `in a window, back to live is back to the picked moment`() {
        val window = RadarArchive.Window(1_000_200L, 1_000_800L, 1_000_500L)
        val commands = listOf(Command.Show(1_000_200L), Command.ResetToLatest)
        assertEquals(listOf(Command.Show(1_000_200L), Command.Show(1_000_500L)), RadarArchive.commands(commands, window))
        assertEquals(commands, RadarArchive.commands(commands, null))
    }

    @Test
    fun `opening a window sets from, to and t on the page's own address`() {
        val script = RadarArchive.openScript(RadarArchive.Window(1_796_083_200L, 1_796_094_000L, 1_796_088_600L))
        assertTrue(script, script.contains("""{"from":"20261201T0000Z","to":"20261201T0300Z","t":"20261201T0130Z"}"""))
        assertTrue(script, script.contains("new URLSearchParams(window.location.search)"))
        assertTrue(script, script.contains("PopStateEvent(\"popstate\""))
    }

    @Test
    fun `the first window is pushed and marked, one picked inside it replaces it`() {
        val script = RadarArchive.openScript(RadarArchive.Window(1_796_083_200L, 1_796_094_000L, 1_796_088_600L))
        assertTrue(script, script.contains("if (state && state.meteocoolArchive) {\n    window.history.replaceState(state"))
        assertTrue(script, script.contains("pushState(Object.assign({}, state, { meteocoolArchive: true })"))
    }

    @Test
    fun `leaving pops the entry the window pushed, or takes the window out in place`() {
        val script = RadarArchive.LEAVE_SCRIPT
        assertTrue(script, script.contains("if (state && state.meteocoolArchive) { window.history.back(); return; }"))
        assertTrue(script, script.contains("window.history.replaceState(state"))
        assertFalse(script, script.contains("pushState"))
        assertTrue(script, script.trimEnd().endsWith("""})(["from","to","t"]);"""))
    }

    private val window = RadarArchive.Window(1_796_083_200L, 1_796_094_000L, 1_796_088_600L)

    @Test
    fun `the page's radar window is read back, with the frame its address names`() {
        assertEquals(window, RadarArchive.pageWindow("""{"start":1796083200,"end":1796094000,"t":"20261201T0130Z"}"""))
        // Off the grid, and with no frame, an unreadable one or one outside: the window's end.
        assertEquals(window.copy(anchor = window.end), RadarArchive.pageWindow("""{"start":1796083320,"end":1796094240,"t":null}"""))
        assertEquals(window.copy(anchor = window.end), RadarArchive.pageWindow("""{"start":1796083200,"end":1796094000,"t":"yesterday"}"""))
        assertEquals(window.copy(anchor = window.end), RadarArchive.pageWindow("""{"start":1796083200,"end":1796094000,"t":"20261202T0130Z"}"""))
        assertEquals(window.copy(anchor = window.end), RadarArchive.pageWindow("""{"start":1796083200,"end":1796094000}"""))
        assertEquals(1_796_088_600L, RadarArchive.frameTime("20261201T0130Z"))
        assertNull(RadarArchive.frameTime("2026-12-01"))
    }

    @Test
    fun `a live page, or an answer that is no window, has none`() {
        assertNull(RadarArchive.pageWindow("null"))
        assertNull(RadarArchive.pageWindow(null))
        assertNull(RadarArchive.pageWindow("\"\""))
        assertNull(RadarArchive.pageWindow("""{"start":1796094000,"end":1796083200}"""))
        assertNull(RadarArchive.pageWindow("""{"start":"1796083200","end":1796094000}"""))
        assertNull(RadarArchive.pageWindow("""{"end":1796094000}"""))
        assertTrue(RadarArchive.PAGE_WINDOW_SCRIPT.contains("window.radar"))
    }

    @Test
    fun `the page is reset onto live only once the live grid has a newest frame past the window`() {
        val script = RadarArchive.resetScript(window.end)
        assertTrue(script, script.contains("if (!r || r.pastWindow) return false;"))
        assertTrue(script, script.contains("m > 1796094000"))
        assertTrue(script, script.contains("if (!f || !f.url) return false; r.resetToLatest(); return true;"))
    }

    @Test
    fun `the window is taken out of an address, the rest kept`() {
        assertEquals(
            "?latLonZ=48.1,11.5,7&toolbar=no",
            RadarArchive.withoutWindow("?from=20261201T0000Z&latLonZ=48.1,11.5,7&to=20261201T0300Z&t=20261201T0130Z&toolbar=no"),
        )
        assertNull(RadarArchive.withoutWindow("?from=20261201T0000Z&to=20261201T0300Z"))
        assertEquals("?layer=radar", RadarArchive.withoutWindow("?layer=radar"))
        assertNull(RadarArchive.withoutWindow(null))
    }

    @Test
    fun `the sheet follows the window in the page's address by its ends`() {
        assertEquals(RadarArchive.Follow.Keep, RadarArchive.follow(null, null))
        assertEquals(RadarArchive.Follow.Leave, RadarArchive.follow(window, null))
        assertEquals(RadarArchive.Follow.Enter(window), RadarArchive.follow(null, window))
        // The page writes the frame it shows into t as the sheet scrubs.
        assertEquals(RadarArchive.Follow.Keep, RadarArchive.follow(window, window.copy(anchor = window.start)))
        val later = window.copy(start = window.start + 3600, end = window.end + 3600)
        assertEquals(RadarArchive.Follow.Enter(later), RadarArchive.follow(window, later))
    }
}
