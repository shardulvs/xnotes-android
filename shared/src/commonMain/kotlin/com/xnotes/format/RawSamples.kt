package com.xnotes.format

class RawSamples {

    var xs = DoubleArray(INITIAL)
        private set
    var ys = DoubleArray(INITIAL)
        private set
    var ps = DoubleArray(INITIAL)
        private set

    var ts: DoubleArray? = null
        private set

    var ws: DoubleArray? = null
        private set

    var n = 0
        private set

    fun add(x: Double, y: Double, pressure: Double, time: Double, width: Double = 0.0) {
        if (n == xs.size) {
            val c = n * 2
            xs = xs.copyOf(c)
            ys = ys.copyOf(c)
            ps = ps.copyOf(c)
            ts = ts?.copyOf(c)
            ws = ws?.copyOf(c)
        }
        xs[n] = x
        ys[n] = y
        ps[n] = pressure
        if (time != 0.0 && ts == null) ts = DoubleArray(xs.size) // earlier samples were zero
        ts?.set(n, time)
        if (width > 0.0 && ws == null) ws = DoubleArray(xs.size) // earlier samples had none, so none are kept
        ws?.set(n, width)
        n++
    }

    private companion object {
        const val INITIAL = 64
    }
}
