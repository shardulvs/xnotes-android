package com.xnotes.core.infinite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InkLatencyTest {

    private fun ms(t: Double) = (t * 1_000_000).toLong()

    private fun reads(stroke: Int, vararg at: Double) = PenReads(stroke, LongArray(at.size) { ms(at[it]) })

    @Test
    fun `nothing drawn has no latency`() {
        assertNull(InkLatency().averageMs)
    }

    @Test
    fun `every sample counts once, however many one draw carried`() {
        val latency = InkLatency()
        latency.drawn(reads(1, 100.0, 104.0), ms(108.0))
        latency.drawn(reads(1, 110.0), ms(113.0))
        assertEquals((8.0 + 4.0 + 3.0) / 3, latency.averageMs!!, 1e-6)
    }

    @Test
    fun `a new stroke starts again`() {
        val latency = InkLatency()
        latency.drawn(reads(1, 100.0), ms(150.0))
        latency.drawn(reads(2, 200.0), ms(206.0))
        assertEquals(6.0, latency.averageMs!!, 1e-6)
    }

    @Test
    fun `a late draw of the stroke before is not this one's`() {
        val latency = InkLatency()
        latency.drawn(reads(2, 200.0), ms(206.0))
        latency.drawn(reads(1, 100.0), ms(190.0))
        assertEquals(6.0, latency.averageMs!!, 1e-6)
    }

    @Test
    fun `a clock that has run for months keeps its precision`() {
        val latency = InkLatency()
        val start = 90L * 24 * 3600 * 1_000_000_000
        latency.drawn(PenReads(1, LongArray(5000) { start + it * 1000L }), start + 6_000_000)
        assertEquals(6.0 - 4999 * 0.001 / 2, latency.averageMs!!, 1e-6)
    }
}
