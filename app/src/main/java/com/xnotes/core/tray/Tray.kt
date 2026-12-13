package com.xnotes.core.tray

enum class TrayItem(val id: String) {
    TIMER("timer"),
    POMODORO("pomodoro"),
    STOPWATCH("stopwatch"),
    CLOCK("clock"),
    HIDE_TOOLBAR("hide_toolbar"),
    PREFERENCES("preferences");

    companion object {
        fun of(id: String): TrayItem? = entries.firstOrNull { it.id == id }

        fun toggle(items: List<TrayItem>, item: TrayItem): List<TrayItem> =
            if (item in items) items - item else listOf(item) + items
    }
}

enum class Run { IDLE, RUNNING, PAUSED, DONE }

const val MINUTE_MS = 60_000L

const val BLINK_MS = 60_000L

data class Span(
    val lengthMs: Long,
    val run: Run = Run.IDLE,
    val endsAt: Long = 0L,
    val leftMs: Long = lengthMs,
    val doneAt: Long = 0L,
) {
    fun left(now: Long): Long = when (run) {
        Run.RUNNING -> (endsAt - now).coerceAtLeast(0L)
        Run.DONE -> 0L
        else -> leftMs
    }

    fun fraction(now: Long): Float = if (lengthMs <= 0L) 0f else (left(now).toFloat() / lengthMs).coerceIn(0f, 1f)

    fun start(now: Long): Span = Span(lengthMs, Run.RUNNING, endsAt = now + lengthMs, leftMs = lengthMs)

    fun pause(now: Long): Span = if (run == Run.RUNNING) copy(run = Run.PAUSED, leftMs = left(now)) else this

    fun resume(now: Long): Span = if (run == Run.PAUSED) copy(run = Run.RUNNING, endsAt = now + leftMs) else this

    fun add(ms: Long): Span = when (run) {
        Run.RUNNING -> copy(lengthMs = lengthMs + ms, endsAt = endsAt + ms)
        Run.PAUSED -> copy(lengthMs = lengthMs + ms, leftMs = leftMs + ms)
        else -> this
    }

    fun settle(now: Long): Span = if (run == Run.RUNNING && now >= endsAt) copy(run = Run.DONE, leftMs = 0L, doneAt = endsAt) else this

    fun blinking(now: Long): Boolean = run == Run.DONE && now - doneAt < BLINK_MS
}

data class Countdown(val setMs: Long = DEFAULT_MS, val span: Span = Span(DEFAULT_MS)) {
    val run: Run get() = span.run

    fun withSet(ms: Long): Countdown {
        if (run != Run.IDLE) return this
        val set = ms.coerceIn(MIN_MS, MAX_MS)
        return Countdown(set, Span(set))
    }

    fun start(now: Long): Countdown = copy(span = Span(setMs).start(now))

    fun toggle(now: Long): Countdown = copy(span = if (run == Run.RUNNING) span.pause(now) else span.resume(now))

    fun addMinute(): Countdown = copy(span = span.add(MINUTE_MS))

    fun reset(): Countdown = copy(span = Span(setMs))

    fun settle(now: Long): Countdown = copy(span = span.settle(now))

    companion object {
        const val DEFAULT_MS = 10 * MINUTE_MS
        const val MIN_MS = MINUTE_MS
        const val MAX_MS = 180 * MINUTE_MS
        val PRESETS = listOf(5, 10, 15, 25, 45, 60)
    }
}

enum class Phase { FOCUS, BREAK, LONG_BREAK }

data class Pomodoro(
    val focusMin: Int = 25,
    val breakMin: Int = 5,
    val longMin: Int = 15,
    val phase: Phase = Phase.FOCUS,
    val round: Int = 1,
    val span: Span = Span(25 * MINUTE_MS),
) {
    val run: Run get() = span.run

    fun minutes(p: Phase): Int = when (p) {
        Phase.FOCUS -> focusMin
        Phase.BREAK -> breakMin
        Phase.LONG_BREAK -> longMin
    }

    fun toggle(now: Long): Pomodoro = when (run) {
        Run.IDLE -> copy(phase = Phase.FOCUS, round = 1, span = Span(focusMin * MINUTE_MS).start(now))
        Run.RUNNING -> copy(span = span.pause(now))
        Run.PAUSED -> copy(span = span.resume(now))
        Run.DONE -> next(now)
    }

    fun next(now: Long): Pomodoro {
        val (p, r) = when (phase) {
            Phase.FOCUS -> (if (round % ROUNDS == 0) Phase.LONG_BREAK else Phase.BREAK) to round
            Phase.BREAK -> Phase.FOCUS to round + 1
            Phase.LONG_BREAK -> Phase.FOCUS to 1
        }
        return copy(phase = p, round = r, span = Span(minutes(p) * MINUTE_MS).start(now))
    }

    fun acknowledge(now: Long): Pomodoro = if (run == Run.DONE) next(now) else this

    fun reset(): Pomodoro = copy(phase = Phase.FOCUS, round = 1, span = Span(focusMin * MINUTE_MS))

    fun settle(now: Long): Pomodoro = copy(span = span.settle(now))

    fun withLengths(focus: Int = focusMin, brk: Int = breakMin, long: Int = longMin): Pomodoro {
        val next = copy(focusMin = focus.coerceIn(5, 90), breakMin = brk.coerceIn(1, 30), longMin = long.coerceIn(5, 60))
        return if (run == Run.IDLE) next.reset() else next
    }

    companion object {
        const val ROUNDS = 4
    }
}

data class Stopwatch(val run: Run = Run.IDLE, val startedAt: Long = 0L, val accMs: Long = 0L) {
    fun elapsed(now: Long): Long = accMs + if (run == Run.RUNNING) (now - startedAt).coerceAtLeast(0L) else 0L

    fun toggle(now: Long): Stopwatch =
        if (run == Run.RUNNING) Stopwatch(Run.PAUSED, accMs = elapsed(now)) else Stopwatch(Run.RUNNING, startedAt = now, accMs = accMs)

    fun reset(): Stopwatch = Stopwatch()
}

object TrayTime {
    fun countdown(ms: Long): String = clock((ms.coerceAtLeast(0L) + 999L) / 1000L)

    fun elapsed(ms: Long, tenths: Boolean = false): String {
        val m = ms.coerceAtLeast(0L)
        val s = clock(m / 1000L)
        return if (tenths) "$s.${m % 1000L / 100L}" else s
    }

    private fun clock(totalSeconds: Long): String {
        val h = totalSeconds / 3600L
        val m = totalSeconds % 3600L / 60L
        val s = totalSeconds % 60L
        val ss = s.toString().padStart(2, '0')
        return if (h > 0L) "$h:${m.toString().padStart(2, '0')}:$ss" else "$m:$ss"
    }
}
