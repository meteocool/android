package com.meteocool.ui.map

import com.meteocool.ui.map.ForecastPlayback.Command
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForecastPlaybackTest {
    private val steps = listOf(100L, 200L, 300L, 400L)

    private fun playback(liveIndex: Int? = 2) = ForecastPlayback().also { it.update(steps, liveIndex) }

    @Test
    fun `play starts at the first frame and each tick shows the next until the end returns to live`() {
        val playback = playback()

        assertEquals(listOf(Command.Show(100)), playback.play())
        assertTrue(playback.playing)
        assertEquals(listOf(Command.Show(200)), playback.tick())
        assertEquals(listOf(Command.Show(300)), playback.tick())
        assertEquals(listOf(Command.Show(400)), playback.tick())
        assertEquals(listOf(Command.ResetToLatest), playback.tick())
        assertFalse(playback.playing)
        assertNull(playback.index)
    }

    @Test
    fun `pause holds the frame and ticks do nothing until play goes on from it`() {
        val playback = playback()
        playback.play()
        playback.tick()

        playback.pause()

        assertEquals(emptyList<Command>(), playback.tick())
        assertEquals(1, playback.index)
        assertEquals(listOf(Command.Show(200)), playback.play())
        assertEquals(listOf(Command.Show(300)), playback.tick())
    }

    @Test
    fun `play from the last frame starts over`() {
        val playback = playback()
        playback.seek(3)

        assertEquals(listOf(Command.Show(100)), playback.play())
    }

    @Test
    fun `scrubbing shows a frame, and the newest observation's own frame is live`() {
        val playback = playback()

        assertEquals(listOf(Command.Show(400)), playback.seek(3))
        assertEquals(listOf(Command.ResetToLatest), playback.seek(2))
        assertNull(playback.index)
        assertEquals(listOf(Command.Show(100)), playback.seek(-5))
        assertEquals(listOf(Command.Show(400)), playback.seek(99))
    }

    @Test
    fun `stop returns to live only when the map had left it`() {
        val playback = playback()

        assertEquals(emptyList<Command>(), playback.stop())
        playback.play()
        assertEquals(listOf(Command.ResetToLatest), playback.stop())
        assertFalse(playback.playing)
    }

    @Test
    fun `nothing plays without frames`() {
        val playback = ForecastPlayback()

        assertEquals(emptyList<Command>(), playback.play())
        assertEquals(emptyList<Command>(), playback.seek(0))
        assertFalse(playback.playing)
    }

    @Test
    fun `a new forecast keeps the shown frame in time, or ends the loop when it is gone`() {
        val playback = playback()
        playback.seek(1)

        assertEquals(emptyList<Command>(), playback.update(listOf(0L) + steps, 3))
        assertEquals(2, playback.index)
        assertEquals(listOf(Command.ResetToLatest), playback.update(listOf(300L, 400L), 0))
        assertNull(playback.index)
        assertFalse(playback.playing)
    }

    @Test
    fun `dragging over the frame already shown asks nothing more of the page`() {
        val playback = playback()

        assertEquals(emptyList<Command>(), playback.seek(2))
        assertEquals(listOf(Command.Show(100)), playback.seek(0))
        assertEquals(emptyList<Command>(), playback.seek(0))
        assertEquals(listOf(Command.ResetToLatest), playback.seek(2))
        assertEquals(emptyList<Command>(), playback.seek(2))
    }

    @Test
    fun `the selected frame is the shown one, else the live one`() {
        val playback = playback()

        assertEquals(2, playback.selected)
        playback.seek(0)
        assertEquals(0, playback.selected)
        playback.stop()
        assertEquals(2, playback.selected)
        assertNull(playback(liveIndex = null).selected)
        assertNull(ForecastPlayback().selected)
    }

    @Test
    fun `play goes on from the scrubbed frame`() {
        val playback = playback()
        playback.seek(1)

        assertEquals(listOf(Command.Show(200)), playback.play())
        assertEquals(listOf(Command.Show(300)), playback.tick())
    }
}
