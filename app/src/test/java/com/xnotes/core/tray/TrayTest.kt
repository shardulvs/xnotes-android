package com.xnotes.core.tray

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrayTest {

    private val t0 = 1_000_000L

    @Test fun aNewItemJoinsAtTheFarEndAndLeavesWhenUnticked() {
        var items = TrayItem.toggle(emptyList(), TrayItem.CLOCK)
        items = TrayItem.toggle(items, TrayItem.TIMER)
        assertEquals(listOf(TrayItem.TIMER, TrayItem.CLOCK), items)
        assertEquals(listOf(TrayItem.CLOCK), TrayItem.toggle(items, TrayItem.TIMER))
    }

    @Test fun aTimerRunsOutByTheWallClockEvenUnwatched() {
        val c = Countdown().withSet(5 * MINUTE_MS).start(t0)
        assertEquals(Run.RUNNING, c.settle(t0 + 4 * MINUTE_MS).run)
        val done = c.settle(t0 + 60 * MINUTE_MS)
        assertEquals(Run.DONE, done.run)
        assertEquals(t0 + 5 * MINUTE_MS, done.span.doneAt)
        assertFalse(done.span.blinking(t0 + 60 * MINUTE_MS))
        assertTrue(done.span.blinking(t0 + 5 * MINUTE_MS + 1000))
    }

    @Test fun pausingKeepsWhatIsLeft() {
        val c = Countdown().withSet(10 * MINUTE_MS).start(t0)
        val paused = c.toggle(t0 + 3 * MINUTE_MS)
        assertEquals(7 * MINUTE_MS, paused.span.left(t0 + 50 * MINUTE_MS))
        val resumed = paused.toggle(t0 + 50 * MINUTE_MS)
        assertEquals(Run.DONE, resumed.settle(t0 + 57 * MINUTE_MS).run)
        assertEquals(Run.RUNNING, resumed.settle(t0 + 56 * MINUTE_MS).run)
    }

    @Test fun aMinuteMoreAndTheLengthOnlyChangesWhileWaiting() {
        val c = Countdown().withSet(2 * MINUTE_MS).start(t0).addMinute()
        assertEquals(3 * MINUTE_MS, c.span.left(t0))
        assertEquals(2 * MINUTE_MS, c.withSet(20 * MINUTE_MS).setMs)
        assertEquals(Countdown.MIN_MS, Countdown().withSet(0).setMs)
        assertEquals(Run.IDLE, c.reset().run)
        assertEquals(2 * MINUTE_MS, c.reset().span.left(t0))
    }

    @Test fun pomodoroTakesTheLongBreakAfterTheFourthFocus() {
        var p = Pomodoro().toggle(t0)
        val seen = mutableListOf(p.phase to p.round)
        var now = t0
        repeat(8) {
            now += p.minutes(p.phase) * MINUTE_MS
            p = p.settle(now)
            assertEquals(Run.DONE, p.run)
            p = p.acknowledge(now)
            seen += p.phase to p.round
        }
        assertEquals(
            listOf(
                Phase.FOCUS to 1, Phase.BREAK to 1, Phase.FOCUS to 2, Phase.BREAK to 2, Phase.FOCUS to 3,
                Phase.BREAK to 3, Phase.FOCUS to 4, Phase.LONG_BREAK to 4, Phase.FOCUS to 1,
            ),
            seen,
        )
    }

    @Test fun pomodoroLengthsWaitForTheNextPhase() {
        val running = Pomodoro().toggle(t0).withLengths(focus = 50)
        assertEquals(25 * MINUTE_MS, running.span.lengthMs)
        assertEquals(50 * MINUTE_MS, Pomodoro().withLengths(focus = 50).span.lengthMs)
        assertEquals(90, Pomodoro().withLengths(focus = 500).focusMin)
    }

    @Test fun theStopwatchLeavesOutTheTimeItSatPaused() {
        val w = Stopwatch().toggle(t0).toggle(t0 + 2000).toggle(t0 + 10_000)
        assertEquals(5000L, w.elapsed(t0 + 13_000))
        assertEquals(0L, w.reset().elapsed(t0 + 13_000))
    }

    @Test fun timesReadAsAClockDoes() {
        assertEquals("9:41", TrayTime.countdown(9 * MINUTE_MS + 40_001))
        assertEquals("0:00", TrayTime.countdown(0))
        assertEquals("0:01", TrayTime.countdown(1))
        assertEquals("1:02:03", TrayTime.countdown(3_723_000))
        assertEquals("3:07", TrayTime.elapsed(187_900))
        assertEquals("3:07.9", TrayTime.elapsed(187_900, tenths = true))
    }
}
