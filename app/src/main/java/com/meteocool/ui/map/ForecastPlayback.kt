package com.meteocool.ui.map

/**
 * The play button's loop, as a state machine with no clock and no WebView.
 *
 * The page has no play and pause the app can press, and its own player is
 * switched off (`toolbar=no`), so the app steps the radar itself: each
 * [Command.Show] is one `window.radar.setSource(step)`. The sheet owns the
 * timer and calls [tick]; this decides what each tick does.
 *
 * [index] is the frame being shown, or null while the map follows the newest
 * observation by itself. Playing and scrubbing leave live; reaching the end,
 * stopping and scrubbing back onto the newest observation return to it.
 */
class ForecastPlayback {

    sealed interface Command {
        /** Show this frame, without touching the page's own play state. */
        data class Show(val step: Long) : Command

        /** Back to following the newest observation. */
        data object ResetToLatest : Command
    }

    var steps: List<Long> = emptyList()
        private set

    /** The step of the newest observation, which is "live". */
    private var liveStep: Long? = null

    var playing = false
        private set

    /** The shown frame, or null while live. */
    var index: Int? = null
        private set

    /**
     * A new forecast replaces the steps. The shown frame stays where it was in
     * time; a frame that is gone ends the loop and returns to live.
     */
    fun update(steps: List<Long>, liveIndex: Int?): List<Command> {
        val shown = index?.let { this.steps.getOrNull(it) }
        this.steps = steps
        liveStep = liveIndex?.let { steps.getOrNull(it) }
        if (shown == null) return emptyList()
        val moved = steps.indexOf(shown)
        if (moved >= 0) {
            index = moved
            return emptyList()
        }
        return stop()
    }

    /** From the shown frame, or from the first when live or at the end. */
    fun play(): List<Command> {
        if (steps.isEmpty()) return emptyList()
        val from = index?.takeIf { it < steps.lastIndex } ?: 0
        playing = true
        index = from
        return listOf(Command.Show(steps[from]))
    }

    /** Holds the frame being shown. */
    fun pause() {
        playing = false
    }

    fun tick(): List<Command> {
        if (!playing) return emptyList()
        val next = (index ?: -1) + 1
        if (next > steps.lastIndex) return stop()
        index = next
        return listOf(Command.Show(steps[next]))
    }

    /**
     * Puts the map on frame [position]; the newest observation's own frame is live, not a still. A drag
     * reports every move, so the frame already shown asks nothing more of the page.
     */
    fun seek(position: Int): List<Command> {
        val target = position.coerceIn(0, (steps.size - 1).coerceAtLeast(0))
        val step = steps.getOrNull(target) ?: return emptyList()
        if (step == liveStep) {
            if (index == null) return emptyList()
            index = null
            return listOf(Command.ResetToLatest)
        }
        if (index == target) return emptyList()
        index = target
        return listOf(Command.Show(step))
    }

    /** The frame the map shows: the held or played one, else the newest observation's. Null without frames. */
    val selected: Int? get() = index ?: liveStep?.let { steps.indexOf(it) }?.takeIf { it >= 0 }

    /** Ends the loop and returns the map to live, if it left it. */
    fun stop(): List<Command> {
        playing = false
        if (index == null) return emptyList()
        index = null
        return listOf(Command.ResetToLatest)
    }
}
