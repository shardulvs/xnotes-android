package com.xnotes.core.infinite

/** When the samples behind one tail were read, and the stroke they belong to. */
class PenReads(val stroke: Int, val at: LongArray)

/** How long the last stroke's pen samples took to be drawn on average, in ns from when the digitizer read each. */
class InkLatency {

    private var stroke = 0
    private var samples = 0
    private var total = 0.0

    /** Every sample in [reads] was drawn at [drawnAt]. A newer stroke starts the average again. */
    fun drawn(reads: PenReads, drawnAt: Long) {
        if (reads.stroke < stroke) return
        if (reads.stroke > stroke) {
            stroke = reads.stroke
            samples = 0
            total = 0.0
        }
        for (at in reads.at) total += drawnAt - at
        samples += reads.at.size
    }

    /** The average in milliseconds, or null before anything has been drawn. */
    val averageMs: Double? get() = if (samples == 0) null else total / samples / NS_PER_MS

    private companion object {
        const val NS_PER_MS = 1_000_000.0
    }
}
