package com.xnotes.canvas

import android.os.Debug
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.Rgba
import com.xnotes.core.pal.FontSpec
import com.xnotes.platform.AndroidRenderer
import com.xnotes.platform.AndroidText
import com.xnotes.platform.PdfiumDocument
import kotlin.concurrent.thread

/**
 * A translucent, non-interactive debug HUD at the top right of what the toolbar leaves clear,
 * toggled by the Show debug menu gesture (four fingers unless changed). It reports the live frame
 * rate, what the page caches hold and memory use.
 *
 * Frame timing is sampled in [CanvasView.onDraw]; while the HUD is up a low-rate idle ticker keeps
 * repainting it (independent of interaction), so the rate falls to 0 when idle instead of freezing and
 * the memory/autosave readouts stay live. The HUD is drawn as plain pixels on top of the frame and
 * never reads input, so it cannot interfere with stylus/finger drawing underneath it.
 */
class DebugOverlay {
    var enabled = false
        private set

    /** What the front buffer is doing, when there is one; installed by the host. */
    var frontHud: () -> String? = { null }

    /** How long the last front-buffered stroke took from pen to ink, or null where it is not timed; installed by the host. */
    var latencyHud: () -> String? = { null }

    /** Seconds autoscroll needs to reach the end of the note, or null while it is off; installed by the host. */
    var autoScrollHud: () -> Double? = { null }

    /** What the tabs off screen hold against their budget, or null with one tab open; installed by the host. */
    var tabsHud: () -> String? = { null }

    fun toggle() {
        enabled = !enabled
    }

    // Frame timing, sampled once per painted frame (smoothed; see [sampleFrame]).
    private var lastFrameNs = 0L
    private var fps = 0.0
    private var frameMs = 0.0

    // Process memory in MB (total PSS / native heap / graphics), re-sampled at most once a second.
    private var lastMemSampleNs = 0L
    @Volatile private var pssMb = 0.0
    @Volatile private var nativeMb = 0.0
    @Volatile private var gfxMb = 0.0

    /**
     * Record one painted frame. A gap longer than [IDLE_GAP_NS] means the canvas stopped
     * repainting (the HUD's idle ticker produced this frame), so the rate reads 0 — the EMA
     * then re-seeds cleanly from the next active frame.
     */
    fun sampleFrame(nowNs: Long) {
        val last = lastFrameNs
        lastFrameNs = nowNs
        if (last == 0L) return
        val dtNs = nowNs - last
        if (dtNs <= 0L) return
        if (dtNs > IDLE_GAP_NS) { // idle: no real repaints since the last frame
            fps = 0.0
            frameMs = 0.0
            return
        }
        val instFps = 1_000_000_000.0 / dtNs
        val instMs = dtNs / 1_000_000.0
        fps = if (fps == 0.0) instFps else fps * (1 - SMOOTH) + instFps * SMOOTH
        frameMs = if (frameMs == 0.0) instMs else frameMs * (1 - SMOOTH) + instMs * SMOOTH
    }

    /**
     * Re-read total PSS, native-heap and graphics memory from the OS, throttled to [MEM_SAMPLE_NS]
     * (~1s) and on a thread of its own: [Debug.getMemoryInfo] walks /proc/self/smaps, long enough to
     * hold up the pen being timed. The idle ticker keeps [draw] running so the values refresh while idle.
     */
    private fun sampleMemory(nowNs: Long) {
        if (lastMemSampleNs != 0L && nowNs - lastMemSampleNs < MEM_SAMPLE_NS) return
        lastMemSampleNs = nowNs
        thread(name = "hud-memory") {
            val info = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
            fun stat(key: String) = (info.getMemoryStat(key)?.toLongOrNull() ?: 0L) / 1024.0 // reported in KB
            pssMb = stat("summary.total-pss")
            nativeMb = stat("summary.native-heap")
            gfxMb = stat("summary.graphics")
        }
    }

    private fun fmtDuration(seconds: Double): String {
        val s = seconds.toLong()
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    private fun fmtBytes(bytes: Long): String =
        if (bytes < 1024 * 1024) "%.0f KB".format(bytes / 1024.0) else "%.2f MB".format(bytes / MB)

    /** One cached layer: the memory it holds, and the screens of it ready above and below the view. */
    private fun layerRow(name: String, layer: CanvasState.LayerSnapshot): String =
        "%s  %.0f MB \u2191%.1f \u2193%.1f".format(name, layer.bytes / MB, layer.above, layer.below)

    fun draw(r: AndroidRenderer, state: CanvasState) {
        if (!enabled) return
        sampleMemory(System.nanoTime())
        val snap = state.cacheSnapshot()
        val rt = Runtime.getRuntime()
        val heapUsedMb = (rt.totalMemory() - rt.freeMemory()) / MB
        val heapMaxMb = rt.maxMemory() / MB

        val pdf = state.document.pages.getOrNull(state.currentPageIndex())?.pdfPage != null
        val lines = buildList {
            autoScrollHud()?.let { add("end in     ${fmtDuration(it)}") }
            add("%.0f fps   %.1f ms".format(fps, frameMs))
            latencyHud()?.let { add("latency   $it") }
            add("cache  %.0f / %.0f MB".format(snap.bytes / MB, snap.budget / MB))
            add(layerRow("ink", snap.ink))
            tabsHud()?.let { add("tabs  $it") }
            if (snap.background.bytes > 0) add(layerRow(if (pdf) "pdf" else "bg ", snap.background))
            add("heap  %.0f / %.0f MB".format(heapUsedMb, heapMaxMb))
            add("pss    %.0f MB".format(pssMb))
            add("native %.0f MB".format(nativeMb))
            add("gfx    %.0f MB".format(gfxMb))
            add("pdfium     ${PdfiumDocument.hud}")
            frontHud()?.let { add("front     $it") }
            add("autosave   ${state.autosaveStatus}")
            if (state.lastOpenTotalMs >= 0) {
                add("open       ${state.lastOpenTotalMs} ms")
                add(" read      ${state.lastOpenReadMs} ms")
                add("  inflate  ${state.lastOpenInflateMs} ms")
                add("  parse    ${state.lastOpenParseMs} ms")
                add("  assets   ${state.lastOpenAssetsMs} ms")
                add("  compact  ${state.lastOpenCompactMs} ms")
            }
            if (state.openFileBytes >= 0) {
                add("compact    ${if (state.lastOpenCompacted) "yes" else "no"}")
                add("file orig  ${fmtBytes(state.openFileBytes)}")
            }
            if (state.lastSaveBytes >= 0) add("file live  ${fmtBytes(state.lastSaveBytes)}")
            if (state.lastSaveTotalMs >= 0) {
                add("save       ${state.lastSaveTotalMs} ms")
                add(" snapshot  ${state.lastSaveSnapshotMs} ms")
                add(" encode    ${state.lastSaveEncodeMs} ms")
                add("  json     ${state.lastSaveManifestMs} ms")
                add("   deflate ${state.lastSaveDeflateMs} ms")
                add("   raw     ${fmtBytes(state.lastSaveManifestBytes)}")
                add("  assets   ${state.lastSaveAssetsMs} ms")
                add(" saf copy  ${state.lastSaveCopyMs} ms")
            }
        }
        drawPanel(r, lines, state.viewportW - state.insetRight, state.insetTop)
    }

    companion object {
        /** Draw [lines] as the HUD panel in the corner where [right] meets [top], in px; the canvas's HUD shares it. */
        fun drawPanel(r: AndroidRenderer, lines: List<String>, right: Double, top: Double) {
            // All the rows in one layout, which is quick; a row too long for the panel pushes the rest down.
            val rows = lines.joinToString("\n")
            val textW = PANEL_W - PAD_X * 2
            val rowsH = AndroidText.blockHeight(rows, textW.toInt(), FONT)
            val hintH = AndroidText.blockHeight(HINT, textW.toInt(), HINT_FONT)
            val panelH = PAD_Y * 2 + rowsH + HINT_GAP + hintH
            val x = right - PANEL_W - MARGIN
            val y = top + MARGIN

            r.fillRect(Rect(x, y, PANEL_W, panelH), PANEL_BG)
            r.drawText(rows, Rect(x + PAD_X, y + PAD_Y, textW, rowsH), FONT, TEXT)
            r.drawText(HINT, Rect(x + PAD_X, y + PAD_Y + rowsH + HINT_GAP, textW, hintH), HINT_FONT, TEXT_DIM)
        }

        private const val MB = 1024.0 * 1024.0
        private const val IDLE_GAP_NS = 200_000_000L // deltas longer than 200ms count as idle
        private const val MEM_SAMPLE_NS = 1_000_000_000L // re-read PSS from smaps at most once a second
        private const val SMOOTH = 0.15 // EMA weight on the newest frame

        private const val PANEL_W = 310.0
        private const val MARGIN = 16.0
        private const val PAD_X = 14.0
        private const val PAD_Y = 12.0
        private const val HINT_GAP = 7.0

        private const val HINT = "repeat the gesture to dismiss"
        private val FONT = FontSpec(10.0, bold = true)
        private val HINT_FONT = FontSpec(8.0)
        private val PANEL_BG = Rgba(0, 0, 0, 170)
        private val TEXT = Rgba(238, 238, 238)
        private val TEXT_DIM = Rgba(175, 175, 175)
    }
}
