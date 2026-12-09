package com.meteocool.ui.map

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The radar archive, opened from the forecast sheet.
 *
 * The page keeps a month or so of radar behind the live timeline (core's
 * lib/archive.ts): a "past window" of five-minute steps, which it opens from
 * its address as `from=` and `to=`, with `t=` the frame shown inside it (core's
 * lib/deepLink.ts). `/v3/archive` says what it covers. The app picks a moment,
 * opens a window around it the way a shared link would, and steps the sheet's
 * player through the window's frames with the same `setSource` as live.
 *
 * Times are unix seconds on the radar's five-minute grid.
 */
object RadarArchive {

    /** The grid every frame is on. */
    const val STEP_SECONDS = 300L

    /** How far the window reaches on either side of the picked moment: three hours in all, the page's own default. */
    const val REACH_SECONDS = 90 * 60L

    /** What `/v3/archive` answers for, relative to the API base. */
    const val COVERAGE_PATH = "v3/archive"

    private val gson = Gson()
    private val frameFormat = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmm'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)

    /** The oldest and newest step the archive keeps. */
    data class Coverage(val since: Long, val until: Long)

    /**
     * A past window: [start] to [end], both shown, and the [anchor] the reader picked inside it, which is where
     * the map rests, as it rests on the newest observation while live.
     */
    data class Window(val start: Long, val end: Long, val anchor: Long) {
        val steps: List<Long> get() = (start..end step STEP_SECONDS).toList()
        val anchorIndex: Int get() = ((anchor - start) / STEP_SECONDS).toInt()
    }

    /** `t` on the grid, at or before it. */
    fun onGrid(t: Long): Long = t - Math.floorMod(t, STEP_SECONDS)

    /** The answer of `/v3/archive`, or null for one that says nothing usable. */
    fun parseCoverage(body: String?): Coverage? {
        val json = try {
            gson.fromJson(body ?: return null, JsonObject::class.java) ?: return null
        } catch (e: JsonParseException) {
            return null
        } catch (e: IllegalStateException) {
            return null
        }
        val since = json.number("since") ?: return null
        val until = json.number("until") ?: return null
        val coverage = Coverage(onGrid(since), onGrid(until))
        return coverage.takeIf { it.until > it.since }
    }

    private fun JsonObject.number(name: String): Long? =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
            ?.takeIf { it.isFinite() && it > 0 }?.toLong()

    /**
     * The window opened for a reader who picked [picked]: the moment on the grid, kept inside what the archive
     * covers, and [REACH_SECONDS] either side of it as far as the archive goes. Null when the archive is too
     * short for a window.
     */
    fun window(picked: Long, coverage: Coverage): Window? {
        val anchor = onGrid(picked).coerceIn(coverage.since, coverage.until)
        val start = maxOf(anchor - REACH_SECONDS, coverage.since)
        val end = minOf(anchor + REACH_SECONDS, coverage.until)
        return Window(start, end, anchor).takeIf { end > start }
    }

    /** A time as the page's links spell it: UTC, `20261006T1234Z`. */
    fun frameLink(seconds: Long): String = frameFormat.format(Instant.ofEpochSecond(seconds))

    /**
     * What the sheet's player asks of the page, for the window: the page has no newest frame to return to in
     * one (core's `resetToLatest` does nothing there), so returning is showing the [Window.anchor] again.
     */
    fun commands(commands: List<ForecastPlayback.Command>, window: Window?): List<ForecastPlayback.Command> {
        window ?: return commands
        return commands.map { if (it == ForecastPlayback.Command.ResetToLatest) ForecastPlayback.Command.Show(window.anchor) else it }
    }

    /** The page's address parameters that make a past window. */
    val WINDOW_PARAMETERS = listOf("from", "to", "t")

    /** What `history.state` carries on the entry [openScript] pushed, so that leaving can pop it again. */
    private const val MARK = "meteocoolArchive"

    /**
     * The past window the page's radar is in (core's RadarCapability.pastWindow, which follows its archiveWindow
     * store whoever moves it), with the frame its address names. The app's page does not write its address as the
     * map changes (core's urlState only does on the web), so the window itself has to be asked for.
     */
    const val PAGE_WINDOW_SCRIPT = "(function () { var r = window.radar; var p = r && r.pastWindow; if (!p) return null; " +
        "return { start: p.start, end: p.end, t: new URLSearchParams(window.location.search).get(\"t\") }; })()"

    /** A time as the page's links spell it, or null: the inverse of [frameLink]. */
    fun frameTime(link: String?): Long? = try {
        link?.let { Instant.from(frameFormat.parse(it)).epochSecond }
    } catch (e: java.time.DateTimeException) {
        null
    }

    /**
     * The answer of [PAGE_WINDOW_SCRIPT]: the window's ends on the grid, and the frame `t` as its anchor when it
     * is inside, else the window's end. Null while the page is live, or for an answer that is no window.
     */
    fun pageWindow(result: String?): Window? {
        val json = try {
            gson.fromJson(result ?: return null, JsonObject::class.java) ?: return null
        } catch (e: JsonParseException) {
            return null
        } catch (e: IllegalStateException) {
            return null
        }
        val start = json.number("start")?.let(::onGrid) ?: return null
        val end = json.number("end")?.let(::onGrid) ?: return null
        if (end <= start) return null
        val t = json.get("t")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        val anchor = frameTime(t)?.let(::onGrid)?.takeIf { it in start..end } ?: end
        return Window(start, end, anchor)
    }

    /** [search] without the past window: `null` when nothing else is left. */
    fun withoutWindow(search: String?): String? {
        val kept = search?.removePrefix("?")?.split('&')
            ?.filter { it.isNotEmpty() && it.substringBefore('=') !in WINDOW_PARAMETERS }
        return if (kept.isNullOrEmpty()) null else "?" + kept.joinToString("&")
    }

    /** What the sheet does about the window the page's radar is in. */
    sealed interface Follow {
        /** The page is in the sheet's window, or in none while the sheet is live. */
        data object Keep : Follow
        /** The page opened a window of its own, or left the sheet's for another: the sheet shows that one. */
        data class Enter(val window: Window) : Follow
        /** The page left the window (its archive pill's ×, Back): the sheet goes live. */
        data object Leave : Follow
    }

    /**
     * The sheet's [shown] window against the one the page's radar is in. Only the window's ends count: inside it
     * the frame moves as the sheet scrubs, which is no reason to start the sheet over.
     */
    fun follow(shown: Window?, page: Window?): Follow = when {
        page == null -> if (shown == null) Follow.Keep else Follow.Leave
        shown != null && shown.start == page.start && shown.end == page.end -> Follow.Keep
        else -> Follow.Enter(page)
    }

    /**
     * JavaScript that opens [window] in the loaded page: the page's own address with `from`, `to` and `t` set and
     * everything else kept (the view, the layer, `toolbar=no`), announced the way the back button does, which
     * core's urlState follows. The first window is a new history entry, marked so that [LEAVE_SCRIPT] can pop it;
     * another one picked from inside it replaces it, so the history never grows by more than the one entry.
     */
    fun openScript(window: Window): String {
        val values = mapOf("from" to frameLink(window.start), "to" to frameLink(window.end), "t" to frameLink(window.anchor))
        return """
            (function (values) {
              var params = new URLSearchParams(window.location.search);
              Object.keys(values).forEach(function (key) { params.set(key, values[key]); });
              var url = window.location.pathname + "?" + params.toString() + window.location.hash;
              var state = window.history.state;
              if (state && state.$MARK) {
                window.history.replaceState(state, "", url);
              } else {
                window.history.pushState(Object.assign({}, state, { $MARK: true }), "", url);
              }
              window.dispatchEvent(new PopStateEvent("popstate", { state: window.history.state }));
            })(${gson.toJson(values)});
        """.trimIndent()
    }

    /**
     * JavaScript that puts the page on its newest frame once it is out of a window that ended at [end], answering
     * `true` when it did. Core's Back out of a window asks for "live" before the live grid is there, and the map can
     * still be put back on the window's last frame for a few seconds after (seen on the emulator; core's resets
     * on the grids that follow do not stop it). So it only counts once the newest step is past the window and has a frame to show.
     */
    fun resetScript(end: Long): String = "(function () { var r = window.radar; if (!r || r.pastWindow) return false; " +
        "var m = r.getMostRecentObservation(); var f = m > $end && r.dwdFrame && r.dwdFrame(m); " +
        "if (!f || !f.url) return false; r.resetToLatest(); return true; })()"

    /**
     * JavaScript that leaves the window: Back over the entry [openScript] pushed, which core follows as it does
     * any Back. If the page has pushed entries of its own on top since (a storm opened in the window), the window
     * is taken out of the address in place instead, and nothing is pushed either way.
     */
    val LEAVE_SCRIPT = """
        (function (keys) {
          var state = window.history.state;
          if (state && state.$MARK) { window.history.back(); return; }
          var params = new URLSearchParams(window.location.search);
          if (!keys.some(function (key) { return params.has(key); })) return;
          keys.forEach(function (key) { params.delete(key); });
          var search = params.toString();
          window.history.replaceState(state, "", window.location.pathname + (search ? "?" + search : "") + window.location.hash);
          window.dispatchEvent(new PopStateEvent("popstate", { state: state }));
        })(${gson.toJson(WINDOW_PARAMETERS)});
    """.trimIndent()
}
