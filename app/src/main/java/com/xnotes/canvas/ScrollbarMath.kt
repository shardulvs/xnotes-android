package com.xnotes.canvas

/** Where the note's scrollbar thumb sits along its track, and which touches may grab it. */
object ScrollbarMath {
    /** The thumb's start along the track, in viewport px. */
    fun thumbStart(trackStart: Float, track: Float, thumb: Float, frac: Float): Float =
        trackStart + (track - thumb) * frac.coerceIn(0f, 1f)

    /**
     * True when a touch lands on the thumb: within [band] of the bar's outer edge across it
     * ([across] counts in from that edge), and on the thumb along it, [slop] past either end.
     */
    fun onThumb(along: Float, across: Float, thumbStart: Float, thumb: Float, band: Float, slop: Float): Boolean =
        across <= band && along >= thumbStart - slop && along <= thumbStart + thumb + slop
}
