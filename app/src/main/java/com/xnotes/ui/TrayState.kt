package com.xnotes.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xnotes.core.tray.Countdown
import com.xnotes.core.tray.Phase
import com.xnotes.core.tray.Pomodoro
import com.xnotes.core.tray.Run
import com.xnotes.core.tray.Span
import com.xnotes.core.tray.Stopwatch
import com.xnotes.core.tray.TrayItem
import com.xnotes.platform.JsonStore
import org.json.JSONArray
import org.json.JSONObject

/** The tray at the right of the top bar: what it holds and where its timers are, one set for the window. */
@Stable
class Tray internal constructor(private val store: JsonStore) {

    var items by mutableStateOf<List<TrayItem>>(emptyList())
        private set

    var timer by mutableStateOf(Countdown())
        private set

    var pomodoro by mutableStateOf(Pomodoro())
        private set

    var stopwatch by mutableStateOf(Stopwatch())
        private set

    /** The toolbar is put away; the bar keeps the way back. */
    var toolbarHidden by mutableStateOf(false)
        private set

    var showBattery by mutableStateOf(true)
        private set

    /** The Preferences sheet is open over the note. */
    var preferencesOpen by mutableStateOf(false)

    /** The wall clock as the tray last read it, so its cells move on as it does. */
    var now by mutableLongStateOf(System.currentTimeMillis())
        private set

    init {
        restore()
    }

    fun has(item: TrayItem): Boolean = item in items

    /** Ticked or unticked in the + menu; an item taken away stops whatever it was doing. */
    fun toggle(item: TrayItem) {
        val leaving = item in items
        items = TrayItem.toggle(items, item)
        if (!leaving) return
        when (item) {
            TrayItem.TIMER -> timer = timer.reset()
            TrayItem.POMODORO -> pomodoro = pomodoro.reset()
            TrayItem.STOPWATCH -> stopwatch = stopwatch.reset()
            TrayItem.HIDE_TOOLBAR -> toolbarHidden = false
            TrayItem.PREFERENCES -> preferencesOpen = false
            TrayItem.CLOCK -> Unit
        }
    }

    /** Reads the clock, and lets a timer that has run out say so. */
    fun tick(at: Long = System.currentTimeMillis()) {
        now = at
        timer = timer.settle(at)
        pomodoro = pomodoro.settle(at)
    }

    /** Something on show moves each second, rather than each minute. */
    val busy: Boolean
        get() = (has(TrayItem.TIMER) && (timer.run == Run.RUNNING || timer.span.blinking(now))) ||
            (has(TrayItem.POMODORO) && (pomodoro.run == Run.RUNNING || pomodoro.span.blinking(now))) ||
            (has(TrayItem.STOPWATCH) && stopwatch.run == Run.RUNNING)

    private inline fun act(change: (Long) -> Unit) {
        val at = System.currentTimeMillis()
        tick(at)
        change(at)
    }

    fun setTimer(ms: Long) = act { timer = timer.withSet(ms) }
    fun startTimer() = act { timer = timer.start(it) }
    fun toggleTimer() = act { timer = timer.toggle(it) }
    fun addMinute() = act { timer = timer.addMinute() }
    fun resetTimer() = act { timer = timer.reset() }

    fun togglePomodoro() = act { pomodoro = pomodoro.toggle(it) }
    fun skipPomodoro() = act { pomodoro = pomodoro.next(it) }
    fun resetPomodoro() = act { pomodoro = pomodoro.reset() }
    fun acknowledgePomodoro() = act { pomodoro = pomodoro.acknowledge(it) }
    fun setPomodoro(focus: Int = pomodoro.focusMin, brk: Int = pomodoro.breakMin, long: Int = pomodoro.longMin) =
        act { pomodoro = pomodoro.withLengths(focus, brk, long) }

    fun toggleStopwatch() = act { stopwatch = stopwatch.toggle(it) }
    fun resetStopwatch() = act { stopwatch = stopwatch.reset() }

    fun toggleToolbar() {
        toolbarHidden = !toolbarHidden
    }

    fun toggleBattery() {
        showBattery = !showBattery
    }

    // --- across a restart ---

    fun persist() {
        runCatching {
            store.write(
                JSONObject()
                    .put("items", JSONArray().apply { items.forEach { put(it.id) } })
                    .put("toolbarHidden", toolbarHidden)
                    .put("battery", showBattery)
                    .put("timer", span(timer.span).put("set", timer.setMs))
                    .put(
                        "pomodoro",
                        span(pomodoro.span)
                            .put("focus", pomodoro.focusMin)
                            .put("break", pomodoro.breakMin)
                            .put("long", pomodoro.longMin)
                            .put("phase", pomodoro.phase.name)
                            .put("round", pomodoro.round),
                    )
                    .put(
                        "stopwatch",
                        JSONObject()
                            .put("run", stopwatch.run.name)
                            .put("startedAt", stopwatch.startedAt)
                            .put("acc", stopwatch.accMs),
                    ),
            )
        }
    }

    private fun restore() {
        val o = runCatching { store.read() }.getOrNull() ?: return
        o.optJSONArray("items")?.let { a -> items = (0 until a.length()).mapNotNull { TrayItem.of(a.optString(it)) }.distinct() }
        toolbarHidden = o.optBoolean("toolbarHidden", false) && has(TrayItem.HIDE_TOOLBAR)
        showBattery = o.optBoolean("battery", true)
        o.optJSONObject("timer")?.let { t ->
            val set = t.optLong("set", Countdown.DEFAULT_MS).coerceIn(Countdown.MIN_MS, Countdown.MAX_MS)
            timer = Countdown(set, span(t, set))
        }
        o.optJSONObject("pomodoro")?.let { p ->
            val base = Pomodoro().withLengths(p.optInt("focus", 25), p.optInt("break", 5), p.optInt("long", 15))
            val phase = runCatching { Phase.valueOf(p.optString("phase")) }.getOrDefault(Phase.FOCUS)
            pomodoro = base.copy(phase = phase, round = p.optInt("round", 1).coerceIn(1, Pomodoro.ROUNDS), span = span(p, base.minutes(phase) * 60_000L))
        }
        o.optJSONObject("stopwatch")?.let { w ->
            stopwatch = Stopwatch(runOf(w), w.optLong("startedAt", 0L), w.optLong("acc", 0L)).let { if (it.run == Run.DONE) it.reset() else it }
        }
        tick()
    }

    private fun span(s: Span): JSONObject = JSONObject()
        .put("run", s.run.name)
        .put("length", s.lengthMs)
        .put("endsAt", s.endsAt)
        .put("left", s.leftMs)
        .put("doneAt", s.doneAt)

    private fun span(o: JSONObject, length: Long): Span {
        val len = o.optLong("length", length).takeIf { it > 0L } ?: length
        return Span(len, runOf(o), o.optLong("endsAt", 0L), o.optLong("left", len), o.optLong("doneAt", 0L))
    }

    private fun runOf(o: JSONObject): Run = runCatching { Run.valueOf(o.optString("run")) }.getOrDefault(Run.IDLE)
}
