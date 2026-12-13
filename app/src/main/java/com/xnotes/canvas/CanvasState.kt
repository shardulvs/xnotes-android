package com.xnotes.canvas

import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.Document
import com.xnotes.core.model.DrawingLayers
import com.xnotes.core.model.Page
import com.xnotes.core.model.PageInsets
import com.xnotes.core.audio.InkFade
import com.xnotes.core.model.PageLayers
import com.xnotes.core.model.PageTemplates
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.Rooms
import com.xnotes.core.model.paintPaperStrips
import com.xnotes.core.model.paperStrips
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.Stroke
import com.xnotes.core.model.TextMarkup
import com.xnotes.core.model.insets
import com.xnotes.core.model.resolvedPageColor
import com.xnotes.core.model.resolvedTemplate
import com.xnotes.core.pal.RasterSurface
import com.xnotes.core.pal.Renderer
import com.xnotes.core.pal.SurfaceFactory
import com.xnotes.core.stroke.StrokeGeometry
import com.xnotes.core.tools.Tool
import com.xnotes.ui.theme.Palette
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

internal fun CanvasItem.isHighlighterInk(): Boolean = this is Stroke && this.tool == Tool.HIGHLIGHTER

class Band(val surface: RasterSurface?) {
    var stale = false

    var seq: Int = 0
}

class PageLayer(val grid: BandGrid) {
    val bands = arrayOfNulls<Band>(grid.count)

    val wantedAt = IntArray(grid.count)
    val cover: Rect get() = grid.cover
    val res: Double get() = grid.res

    fun built(): Int = bands.count { it != null }

    fun free(k: Int) {
        bands[k]?.surface?.recycle()
        bands[k] = null
    }

    fun free() {
        for (k in bands.indices) free(k)
    }

    fun bytes(): Long {
        var n = 0L
        for (k in bands.indices) if (bands[k]?.surface != null) n += grid.bytes(k)
        return n
    }
}

class HighlighterCacheEntry(
    val surface: RasterSurface,
    val res: Double,
    val geom: StrokeGeometry,
    val opaque: Rgba,
    val cover: Rect,
    val cuts: List<com.xnotes.core.model.CutEdge> = emptyList(),
)

class RoomView(
    val page: Page,
    val sideways: Boolean,
    val split: Double,
    val resume: Double,
    val shift: Double,
    val anchored: List<CanvasItem>,
    val cover: Rect,
    val live: Boolean = true,
    val color: Rgba? = null,
) {
    val fills: List<CanvasItem> get() = anchored.filter { it is com.xnotes.core.model.ShapeItem && it.isFill }

    val over: List<CanvasItem> get() = anchored.filter { !(it is com.xnotes.core.model.ShapeItem && it.isFill) }
}

sealed class InitialView {
    object FitWidth : InitialView()

    class Restore(val zoom: Double, val scrollX: Double, val scrollY: Double, val fitWidth: Boolean = false) : InitialView()
}

class CanvasState(
    var document: Document,
    private val surfaceFactory: SurfaceFactory,
    palette: Palette,
) {
    var themePalette: Palette = palette

    var palette: Palette
        get() {
            // Paper can change in place without changing the document, page index or theme.
            // Cache the derived palette by the actual contrast decision, not page identity.
            val theme = themePalette
            val page = if (pageRects.isEmpty()) null else document.pages.getOrNull(currentPageIndex())
            val pageLight = page?.let {
                it.pdfPage != null || (effectivePageColor(it) ?: theme.paper).luminance() > 0.5
            }
            val cached = overlayPalette
            if (cached == null || overlayTheme !== theme || overlayPageLight != pageLight) {
                overlayTheme = theme; overlayPageLight = pageLight
                return overlayPaletteFor(theme, pageLight).also { overlayPalette = it }
            }
            return cached
        }
        set(value) { themePalette = value }

    private var overlayTheme: Palette? = null
    private var overlayPageLight: Boolean? = null
    private var overlayPalette: Palette? = null

    private fun overlayPaletteFor(theme: Palette, pageLight: Boolean?): Palette {
        if (pageLight == null) return theme
        if (pageLight != (theme.accent.luminance() > 0.5)) return theme
        val black = com.xnotes.core.model.Rgba(0, 0, 0, 255)
        val white = com.xnotes.core.model.Rgba(255, 255, 255, 255)
        val accent = if (pageLight) black else white
        val onAccent = if (pageLight) white else black
        return theme.copy(accent = accent, materialColors = theme.materialColors.copy(primary = accent, onPrimary = onAccent))
    }

    var zoom: Double = 1.0
    var scrollX: Double = 0.0
    var scrollY: Double = 0.0
    var viewportW: Int = 0
    var viewportH: Int = 0
    var renderScale: Double = 1.0

    var insetLeft: Double = 0.0
    var insetTop: Double = 0.0
    var insetRight: Double = 0.0
    var insetBottom: Double = 0.0
    val clearW: Double get() = viewportW - insetLeft - insetRight
    val clearH: Double get() = viewportH - insetTop - insetBottom

    var readOnly: Boolean = false

    private var edgeMove: EdgeMove? = null

    private class EdgeMove(val top: Boolean, val px: Double, val at: Long)

    fun expectEdgeMove(top: Boolean, px: Double) {
        edgeMove = EdgeMove(top, px, System.nanoTime() / 1_000_000L)
    }

    fun followEdgeMove(oldW: Int, oldH: Int) {
        val m = edgeMove ?: return
        edgeMove = null
        if (System.nanoTime() / 1_000_000L - m.at > EDGE_MOVE_MS) return
        val dw = viewportW - oldW
        val dh = viewportH - oldH
        if (m.top && dw == 0 && abs(abs(dh) - m.px) <= EDGE_MOVE_SLOP) scrollY -= dh
        if (!m.top && dh == 0 && abs(abs(dw) - m.px) <= EDGE_MOVE_SLOP) scrollX -= dw
    }

    fun clearCenter(): Pt = Pt(insetLeft + clearW / 2.0, insetTop + clearH / 2.0)

    var minZoom: Double = MIN_ZOOM
    var maxZoom: Double = MAX_ZOOM

    var cacheLimit: (() -> Long)? = null

    fun cacheBudget(): Long = cacheLimit?.invoke()?.takeIf { it > 0 } ?: CacheBudget.automatic(viewportW, viewportH)

    var overscrollY: Double = 0.0

    var devicePxPerDp: Double = 1.0
    var pageColorOverride: Rgba? = null
    var didInitialFit: Boolean = false

    var pendingInitialView: InitialView? = null

    var sideMargin: Double = MARGIN

    var pageBorders: Boolean = true

    val pageGap: Double get() = sideMargin

    val vertMargin: Double get() = sideMargin

    var viewingMode: ViewingMode = ViewingMode.SINGLE

    var verticalScroll: Boolean = true

    var currentRow: Int = 0

    var flipOffsetX: Double = 0.0
    fun linkedNeighbourRow(): Int? {
        if (verticalScroll || flipOffsetX == 0.0) return null
        val target = currentRow + if (flipOffsetX > 0.0) 1 else -1
        return target.takeIf { it in rowRanges().indices }
    }

    fun linkedPageTravel(rowIndex: Int): Double {
        val rows = rowRanges()
        if (rows.isEmpty() || rowIndex !in rows.indices) return viewportW.toDouble()
        val neighbour = rowBounds(rows[rowIndex])
        val offset = linkedNeighbourOffset(rowIndex)
        // At the end of this drag the neighbour must occupy its regular resting position.
        // Derive travel from the very same geometry used to draw it to avoid snapping.
        val travel = offset.x + rowTargetScroll(rowIndex).x - scrollX
        return kotlin.math.abs(travel)
    }

    fun linkedNeighbourOffset(rowIndex: Int): Pt {
        val rows = rowRanges()
        val current = rowBounds(rows[currentRow.coerceIn(0, rows.lastIndex)])
        val neighbour = rowBounds(rows[rowIndex])
        val gapPx = 100.0 * devicePxPerDp
        val currentLeft = current.left * zoom - scrollX
        val currentRight = current.right * zoom - scrollX
        val targetEdge = if (rowIndex > currentRow) {
            max(viewportW.toDouble(), currentRight + gapPx)
        } else {
            min(0.0, currentLeft - gapPx)
        }
        val neighbourEdge = if (rowIndex > currentRow) neighbour.left else neighbour.right
        return Pt(
            targetEdge - (neighbourEdge * zoom - scrollX),
            scrollY - flipLandingScrollY(rowIndex), // drawn where the turn will land it
        )
    }

    private fun flipLandingScrollY(row: Int): Double {
        val rows = rowRanges()
        val before = rowBounds(rows[currentRow.coerceIn(0, rows.lastIndex)])
        val after = rowBounds(rows[row])
        val sy = if (before.h * zoom >= clearH && after.h * zoom >= clearH) {
            scrollY + (after.top - before.top) * zoom
        } else {
            rowTargetScroll(row).y
        }
        return rowClampedScroll(row, scrollX, sy).y
    }

    var pageFlipAnimating: Boolean = false

    var rotationDeg: Int = 0

    fun insets(page: Page): PageInsets = page.insets(document)

    fun outerW(page: Page): Double = insets(page).let { it.left + page.width + it.right } + roomGrowth(page, true)

    fun outerH(page: Page): Double = insets(page).let { it.top + page.height + it.bottom } + roomGrowth(page, false)

    var roomView: RoomView? = null

    var paintRoomPaper: ((view: RoomView, r: Renderer) -> Unit)? = null

    private fun roomGrowth(page: Page, sideways: Boolean): Double {
        val v = roomView ?: return 0.0
        return if (v.live && v.page === page && v.sideways == sideways) v.shift else 0.0
    }

    fun roomInk(page: Page, v: RoomView, seen: Rect): PageLayer? = roomLayer(ink, page, v, seen)

    fun roomBackground(page: Page, v: RoomView, seen: Rect): PageLayer? =
        if (hasPageBackground(page)) roomLayer(bg, page, v, seen) else null

    private fun roomLayer(store: Layers, page: Page, v: RoomView, seen: Rect): PageLayer? {
        val now = store.now[page]
        if (now != null && now.cover == v.cover) return now.takeIf { it.built() > 0 }
        if (now != null && covers(now, seen)) return null
        return store.before[page]?.takeIf { it.cover == v.cover && it.built() > 0 }
    }

    private fun covers(layer: PageLayer, seen: Rect): Boolean {
        for (k in layer.grid.meeting(seen)) if (layer.bands[k] == null) return false
        return true
    }

    fun hasInkBuilt(page: Page): Boolean = (ink.now[page]?.built() ?: 0) > 0

    fun hasBackgroundBuilt(page: Page): Boolean = hasPageBackground(page) && (bg.now[page]?.built() ?: 0) > 0

    fun settleRoom(view: RoomView) {
        if (view.page.layers.entries.size > 1) {
            // Only grids of the page immediately before this cut can stand in for its new geometry.
            orders.remove(view.page)
            for (store in heldInkStores(view.page)) for (map in listOf(store.now, store.before)) {
                if (map[view.page]?.cover != view.cover) map.remove(view.page)?.free()
            }
        }
        roomView = RoomView(view.page, view.sideways, view.split, view.resume, view.shift, view.anchored, view.cover, live = false, color = view.color)
        for (store in stores) store.gen++
        sharpGen++
        relayout()
    }

    fun shownPage(page: Page): Page {
        val v = roomView ?: return page
        if (!v.live || v.page !== page || v.shift == 0.0) return page
        val rooms = if (v.shift > 0.0) {
            Rooms.opened(page.rooms, v.split, v.shift, v.sideways, v.color)
        } else {
            Rooms.at(page.rooms, (v.split + v.resume) / 2, v.sideways)?.let { Rooms.closed(page.rooms, it, v.split, v.resume) } ?: page.rooms
        }
        return Page(
            page.width + if (v.sideways) v.shift else 0.0, page.height + if (v.sideways) 0.0 else v.shift,
            pdfPage = page.pdfPage, style = page.style, margins = page.margins, pdfTurn = page.pdfTurn, rooms = rooms,
        ).also { it.cover = page.cover }
    }

    fun fillPaper(r: Renderer, page: Page, pr: Rect, shown: Page = shownPage(page)) {
        val paper = paperColor(page)
        r.fillRect(pr, paper)
        val strips = shown.paperStrips(document, paper)
        if (strips.isEmpty()) return
        r.save()
        r.clipRect(pr)
        r.translate(pr.left, pr.top)
        applyPageTransform(r, page)
        paintPaperStrips(r, strips)
        r.restore()
    }

    fun roomSettled(page: Page): Boolean {
        val v = roomView ?: return true
        val seen = seenOf(page) ?: return true
        if (page.layers.entries.size > 1) {
            val ready = isPastResolutionCap() || inkStores(page).all { store ->
                store.now[page]?.let { it.fits(page) && covers(it, seen) } == true
            }
            return ready && roomBackground(page, v, seen) == null
        }
        return roomInk(page, v, seen) == null && roomBackground(page, v, seen) == null
    }

    fun seenOf(page: Page): Rect? {
        val pr = pageRects.getOrNull(indexOfPage[page] ?: return null) ?: return null
        val visible = visibleContentRect()
        if (!pr.intersects(visible)) return null
        return displayRectToPage(page, visible.translate(-pr.left, -pr.top))
    }

    fun footprint(page: Page): Rect {
        val i = insets(page)
        return Rect(-i.left, -i.top, i.left + page.width + i.right, i.top + page.height + i.bottom)
    }

    fun displayW(page: Page): Double = if (rotationDeg == 90 || rotationDeg == 270) outerH(page) else outerW(page)

    fun displayH(page: Page): Double = if (rotationDeg == 90 || rotationDeg == 270) outerW(page) else outerH(page)

    fun displayToPage(page: Page, p: Pt): Pt {
        val i = insets(page)
        val q = when (rotationDeg) {
            90 -> Pt(p.y, outerH(page) - p.x)
            180 -> Pt(outerW(page) - p.x, outerH(page) - p.y)
            270 -> Pt(outerW(page) - p.y, p.x)
            else -> p
        }
        return if (i.isZero) q else Pt(q.x - i.left, q.y - i.top)
    }

    fun pageToDisplay(page: Page, p: Pt): Pt {
        val i = insets(page)
        val q = if (i.isZero) p else Pt(p.x + i.left, p.y + i.top)
        return when (rotationDeg) {
            90 -> Pt(outerH(page) - q.y, q.x)
            180 -> Pt(outerW(page) - q.x, outerH(page) - q.y)
            270 -> Pt(q.y, outerW(page) - q.x)
            else -> q
        }
    }

    fun displayRectToPage(page: Page, r: Rect): Rect =
        Rect.fromPoints(displayToPage(page, Pt(r.left, r.top)), displayToPage(page, Pt(r.right, r.bottom)))

    fun toPageSpace(i: Int, content: Pt): Pt {
        val pr = pageRects[i]
        return displayToPage(document.pages[i], Pt(content.x - pr.left, content.y - pr.top))
    }

    fun fromPageSpace(i: Int, p: Pt): Pt {
        val pr = pageRects[i]
        val d = pageToDisplay(document.pages[i], p)
        return Pt(pr.left + d.x, pr.top + d.y)
    }

    fun toPageSpaceRect(i: Int, r: Rect): Rect =
        Rect.fromPoints(toPageSpace(i, Pt(r.left, r.top)), toPageSpace(i, Pt(r.right, r.bottom)))

    fun fromPageSpaceRect(i: Int, r: Rect): Rect =
        Rect.fromPoints(fromPageSpace(i, Pt(r.left, r.top)), fromPageSpace(i, Pt(r.right, r.bottom)))

    fun vectorToPageSpace(v: Pt): Pt = when (rotationDeg) {
        90 -> Pt(v.y, -v.x)
        180 -> Pt(-v.x, -v.y)
        270 -> Pt(-v.y, v.x)
        else -> v
    }

    fun applyPageTransform(r: Renderer, page: Page) {
        when (rotationDeg) {
            90 -> { r.translate(outerH(page), 0.0); r.rotate(90.0) }
            180 -> { r.translate(outerW(page), outerH(page)); r.rotate(180.0) }
            270 -> { r.translate(0.0, outerW(page)); r.rotate(270.0) }
        }
        val i = insets(page)
        if (!i.isZero) r.translate(i.left, i.top)
    }

    private fun displayAffine(page: Page): Affine {
        val rot = when (rotationDeg) {
            90 -> Affine(0.0, 1.0, -1.0, 0.0, outerH(page), 0.0)
            180 -> Affine(-1.0, 0.0, 0.0, -1.0, outerW(page), outerH(page))
            270 -> Affine(0.0, -1.0, 1.0, 0.0, 0.0, outerW(page))
            else -> Affine.IDENTITY
        }
        val i = insets(page)
        return if (i.isZero) rot else rot.compose(Affine(1.0, 0.0, 0.0, 1.0, i.left, i.top))
    }

    private fun pageAffine(page: Page): Affine {
        val rot = when (rotationDeg) {
            90 -> Affine(0.0, -1.0, 1.0, 0.0, 0.0, outerH(page))
            180 -> Affine(-1.0, 0.0, 0.0, -1.0, outerW(page), outerH(page))
            270 -> Affine(0.0, 1.0, -1.0, 0.0, outerW(page), 0.0)
            else -> Affine.IDENTITY
        }
        val i = insets(page)
        return if (i.isZero) rot else Affine(1.0, 0.0, 0.0, 1.0, -i.left, -i.top).compose(rot)
    }

    fun affineToPageSpace(i: Int, world: Affine): Affine {
        val local = world.translatedFrame(pageRects[i].topLeft)
        val page = document.pages[i]
        if (rotationDeg == 0 && insets(page).isZero) return local
        return pageAffine(page).compose(local.compose(displayAffine(page)))
    }

    var zoomingInProgress: Boolean = false

    var zoomLocked: Boolean = false
    var freeMovement: Boolean = false

    var fitWidthActive: Boolean = false

    var fitHeightActive: Boolean = false

    var isLiftedItem: (CanvasItem) -> Boolean = { false }

    var paintPageBackground: ((page: Page, renderer: Renderer, res: Double, region: Rect) -> Unit)? = null

    var paintFlow: ((page: Page, renderer: Renderer, region: Rect) -> Unit)? = null

    var paintMath: ((page: Page, renderer: Renderer, region: Rect) -> Unit)? = null

    var prefetchMath: ((page: Page, scale: Double) -> Unit)? = null

    var flowLifted: Boolean = false

    private class Layers(val bandPx: Int, val gutter: Int, val part: InkPart? = null) {
        val now = HashMap<Page, PageLayer>()

        val before = HashMap<Page, PageLayer>()

        val pending = HashSet<BandKey>()

        val meanwhile = HashMap<BandKey, Rect>()

        var gen = 0

        fun drop(page: Page) {
            now.remove(page)?.free()
            before.remove(page)?.free()
        }

        fun clear() {
            for (layer in now.values) layer.free()
            for (layer in before.values) layer.free()
            now.clear()
            before.clear()
        }
    }

    private data class BandKey(val page: Page, val index: Int)

    private val ink = Layers(INK_BAND_PX, INK_GUTTER_PX)
    private val bg = Layers(BG_BAND_PX, BG_GUTTER_PX)
    private val userStores = HashMap<InkPart, Layers>()
    private val stores get() = listOf(ink, bg) + userStores.values
    private val orders = HashMap<Page, UserLayerInk>()
    private fun order(page: Page) = orders.getOrPut(page) { UserLayerInk(page) }

    private fun storeFor(part: InkPart) = userStores.getOrPut(part) { Layers(INK_BAND_PX, INK_GUTTER_PX, part) }

    private fun inkStores(page: Page): List<Layers> {
        if (page.layers.entries.size == 1) return listOf(ink)
        return order(page).layers.values.flatMap { layer -> layer.parts.map(::storeFor) }
    }

    private fun heldInkStores(page: Page) =
        if (page.layers.entries.size == 1) listOf(ink) else userStores.values.filter { page in it.now || page in it.before }

    private fun forgetObsoleteInk(page: Page, dropHidden: Boolean) {
        if (page.layers.entries.size > 1) ink.drop(page)
        for (store in userStores.values) {
            if (page !in store.now && page !in store.before) continue
            val entry = page.layers.entries.find { it.id == store.part?.layerId }
            if (page.layers.entries.size == 1 || entry == null || (dropHidden && !entry.visible)) store.drop(page)
        }
    }

    private class Want(val store: Layers, val page: Page, val layer: PageLayer, val index: Int, val distance: Double, val bytes: Long)

    private var wanted: List<Want> = emptyList()
    private var stamp = 0

    private var near: Set<Page> = emptySet()

    private var prefetching = false
    private var pumping = false

    private val indexOfPage = HashMap<Page, Int>()

    private val hlCaches = HashMap<Stroke, HighlighterCacheEntry>()

    private val geomPages = HashSet<Page>()

    var runAsync: (work: () -> Unit) -> Unit = { it() }
    var postToMain: (work: () -> Unit) -> Unit = { it() }
    var onCacheReady: (() -> Unit)? = null

    // Two layers, like the page cache, so an erase can clear ink in a region without
    // disturbing the (PDF/paper) background underneath: [base] holds window bg + paper +
    // background + labels, [ink] holds just the strokes on a transparent surface.
    private class SharpFrame(
        val base: RasterSurface,
        val ink: RasterSurface,
        val sx: Double,
        val sy: Double,
        val z: Double,
        val gen: Int,
        val row: Int,
        val seq: Int,
    )

    private var sharpFrame: SharpFrame? = null
    private var pendingSharp = false

    private val pendingSharpEdits = ArrayList<Pair<Page, Rect>>()

    private var sharpGen = 0

    private class SharpPageSnap(
        val page: Page,
        val pr: Rect,
        val items: InkItems,
        val region: Rect,
        val index: Int,
    )

    var pageRects: List<Rect> = emptyList()
        private set
    var contentW: Double = 2 * MARGIN
        private set
    var contentH: Double = 2 * MARGIN
        private set

    fun rowRanges(): List<IntRange> {
        val n = document.pages.size
        if (n == 0) return emptyList()
        return when (viewingMode) {
            ViewingMode.SINGLE -> (0 until n).map { it..it }
            ViewingMode.DOUBLE -> (0 until n step 2).map { it..min(it + 1, n - 1) }
            ViewingMode.COVER -> buildList {
                add(0..0)
                var i = 1
                while (i < n) {
                    add(i..min(i + 1, n - 1))
                    i += 2
                }
            }
        }
    }

    fun rowOf(pageIndex: Int): IntRange {
        val last = document.pages.lastIndex
        val i = pageIndex.coerceIn(0, last)
        return when (viewingMode) {
            ViewingMode.SINGLE -> i..i
            ViewingMode.DOUBLE -> (i - i % 2).let { it..min(it + 1, last) }
            ViewingMode.COVER ->
                if (i == 0) 0..0 else (if (i % 2 == 1) i else i - 1).let { it..min(it + 1, last) }
        }
    }

    fun relayout() {
        sharpGen++ // page layout / viewport size changed: the sharp viewport must re-render
        val pages = document.pages
        if (pages.isEmpty()) {
            pageRects = emptyList()
            indexOfPage.clear()
            contentW = 2 * sideMargin
            contentH = 2 * vertMargin
            currentRow = 0
            return
        }
        // Rects hold the pages' display footprints — rotation swaps their width/height. A row's
        // pages sit side by side, vertically centred within their row so facing pages align.
        val rows = rowRanges()
        val rowWidths = rows.map { r -> r.sumOf { displayW(pages[it]) } + (r.last - r.first) * pageGap }
        val rowHeights = rows.map { r -> r.maxOf { displayH(pages[it]) } }
        val rects = arrayOfNulls<Rect>(pages.size)
        if (verticalScroll) {
            // Rows stack top-down, centred against the widest row.
            val maxW = rowWidths.max()
            var y = vertMargin
            for ((ri, row) in rows.withIndex()) {
                var x = sideMargin + (maxW - rowWidths[ri]) / 2.0
                for (i in row) {
                    rects[i] = Rect(x, y + (rowHeights[ri] - displayH(pages[i])) / 2.0, displayW(pages[i]), displayH(pages[i]))
                    x += displayW(pages[i]) + pageGap
                }
                y += rowHeights[ri] + pageGap
            }
            contentW = maxW + 2 * sideMargin
            contentH = (y - pageGap) + vertMargin
        } else {
            // Paginated: rows run left-to-right in one strip, each top-aligned below the margin.
            val maxH = rowHeights.max()
            var x = sideMargin
            for ((ri, row) in rows.withIndex()) {
                var rx = x
                for (i in row) {
                    rects[i] = Rect(rx, vertMargin + (rowHeights[ri] - displayH(pages[i])) / 2.0, displayW(pages[i]), displayH(pages[i]))
                    rx += displayW(pages[i]) + pageGap
                }
                x += rowWidths[ri] + pageGap
            }
            contentW = (x - pageGap) + sideMargin
            contentH = maxH + 2 * vertMargin
        }
        pageRects = rects.map { it!! }
        indexOfPage.clear()
        for (i in pages.indices) indexOfPage[pages[i]] = i
        currentRow = currentRow.coerceIn(0, rows.lastIndex)
        clampScroll()
    }

    fun rowIndexOf(pageIndex: Int): Int {
        val first = rowOf(pageIndex).first
        return rowRanges().indexOfFirst { it.first == first }.coerceAtLeast(0)
    }

    fun rowBounds(row: IntRange): Rect {
        var acc: Rect? = null
        for (i in row) pageRects.getOrNull(i)?.let { acc = acc?.union(it) ?: it }
        return acc ?: Rect(0.0, 0.0, 1.0, 1.0)
    }

    fun rowTargetScroll(rowIndex: Int): Pt {
        val rows = rowRanges()
        if (rows.isEmpty()) return Pt(0.0, 0.0)
        val rb = rowBounds(rows[rowIndex.coerceIn(0, rows.lastIndex)])
        val minX = (rb.left - sideMargin) * zoom - insetLeft
        val maxX = (rb.right + sideMargin) * zoom - viewportW + insetRight
        val sx = if (maxX < minX) (minX + maxX) / 2.0 else minX
        val sy = if (rb.h * zoom < clearH) {
            rb.centerY * zoom - clearCenter().y
        } else {
            (rb.top * zoom - TOP_GAP - insetTop).coerceAtLeast(-insetTop)
        }
        return Pt(sx, sy)
    }

    fun atRowEdge(next: Boolean): Boolean {
        val rows = rowRanges()
        if (rows.isEmpty()) return false
        val rb = rowBounds(rows[currentRow.coerceIn(0, rows.lastIndex)])
        val minX = (rb.left - sideMargin) * zoom - insetLeft
        val maxX = (rb.right + sideMargin) * zoom - viewportW + insetRight
        if (maxX < minX) return true // the row fits: both edges at once
        return if (next) scrollX >= maxX - 1.0 else scrollX <= minX + 1.0
    }

    fun syncCurrentRowToScroll() {
        if (verticalScroll) return
        val rows = rowRanges()
        if (rows.isEmpty()) {
            currentRow = 0
            return
        }
        val cx = (scrollX + clearCenter().x) / zoom
        var best = 0
        var bestD = Double.MAX_VALUE
        rows.forEachIndexed { i, row ->
            val d = abs(rowBounds(row).centerX - cx)
            if (d < bestD) {
                bestD = d
                best = i
            }
        }
        currentRow = best
    }

    fun origin(): Pt {
        val cw = contentW * zoom
        val ch = contentH * zoom
        // Paginated (or free movement): the scroll always wins; the whole strip must never be
        // force-centred (a spread or a taller page would push a page off centre, and free movement
        // pans even when the content fits inside the viewport).
        val ox = (if (!verticalScroll || freeMovement || cw >= clearW) -scrollX else insetLeft + (clearW - cw) / 2.0) - flipOffsetX
        val oy = (if (!verticalScroll || freeMovement || ch >= clearH) -scrollY else insetTop + (clearH - ch) / 2.0) - overscrollY
        return Pt(ox, oy)
    }

    fun contentToViewport(p: Pt): Pt {
        val o = origin()
        return Pt(p.x * zoom + o.x, p.y * zoom + o.y)
    }

    fun viewportToContent(p: Pt): Pt {
        val o = origin()
        return Pt((p.x - o.x) / zoom, (p.y - o.y) / zoom)
    }

    fun visibleContentRect(): Rect =
        Rect.fromPoints(viewportToContent(Pt(0.0, 0.0)), viewportToContent(Pt(viewportW.toDouble(), viewportH.toDouble())))

    private fun freeVertical(): Boolean = freeMovement && verticalScroll && pageRects.isNotEmpty()

    // A floating bar lets the scroll run past the content's edges by as much as it covers;
    // free vertical movement lets any page edge reach the middle of the clear area.
    // At deep zoom a margin outgrows half the screen, so free movement keeps whichever reach is longer.
    fun minScrollX(): Double =
        if (freeVertical()) min(-insetLeft, sideMargin * zoom - clearCenter().x) else -insetLeft
    fun minScrollY(): Double =
        if (freeVertical()) min(-insetTop, vertMargin * zoom - clearCenter().y) else -insetTop
    fun maxScrollX(): Double {
        val edge = ceil(contentW * zoom - viewportW + insetRight)
        return if (freeVertical()) max(edge, (contentW - sideMargin) * zoom - clearCenter().x) else max(-insetLeft, edge)
    }
    fun maxScrollY(): Double {
        val edge = ceil(contentH * zoom - viewportH + insetBottom)
        return if (freeVertical()) max(edge, (contentH - vertMargin) * zoom - clearCenter().y) else max(-insetTop, edge)
    }

    fun clampScroll() {
        if (!verticalScroll && pageRects.isNotEmpty()) {
            // Paginated: the scroll window is the current row's span (plus the side margins);
            // a row narrower/shorter than the viewport pins centred/top instead of drifting.
            val c = rowClampedScroll(currentRow, scrollX, scrollY)
            scrollX = c.x
            scrollY = c.y
            return
        }
        scrollX = scrollX.coerceIn(minScrollX(), maxScrollX())
        scrollY = scrollY.coerceIn(minScrollY(), maxScrollY())
    }

    fun rowClampedScroll(rowIndex: Int, sx: Double, sy: Double): Pt {
        val rows = rowRanges()
        if (rows.isEmpty()) return Pt(sx, sy)
        val rb = rowBounds(rows[rowIndex.coerceIn(0, rows.lastIndex)])
        val minX = (rb.left - sideMargin) * zoom - insetLeft
        val maxX = (rb.right + sideMargin) * zoom - viewportW + insetRight
        val cx = if (maxX < minX) (minX + maxX) / 2.0 else sx.coerceIn(minX, maxX)
        if (!freeMovement) {
            // A page that fits sits centred and can't move, and a tall one stops at its margins.
            val minY = (rb.top - vertMargin) * zoom - insetTop
            val maxY = (rb.bottom + vertMargin) * zoom - viewportH + insetBottom
            return Pt(cx, if (maxY < minY) (minY + maxY) / 2.0 else sy.coerceIn(minY, maxY))
        }
        // Free movement: a page moves until its top or bottom edge reaches the middle of the clear area.
        val mid = clearCenter().y
        return Pt(cx, sy.coerceIn(rb.top * zoom - mid, rb.bottom * zoom - mid))
    }

    fun scrollBy(dx: Double, dy: Double) {
        scrollX += dx
        scrollY += dy
        clampScroll()
    }

    fun scrollIntoView(c: Rect, margin: Double) {
        val tl = contentToViewport(Pt(c.left, c.top))
        val br = contentToViewport(Pt(c.right, c.bottom))
        val left = insetLeft + margin
        val right = viewportW - insetRight - margin
        val top = insetTop + margin
        val bottom = viewportH - insetBottom - margin
        if (right <= left || bottom <= top) return
        val dx = if (tl.x < left || br.x > right) (tl.x + br.x) / 2 - (left + right) / 2 else 0.0
        val dy = if (tl.y < top || br.y > bottom) (tl.y + br.y) / 2 - (top + bottom) / 2 else 0.0
        if (dx != 0.0 || dy != 0.0) scrollBy(dx, dy)
    }

    fun effectivePageColor(page: Page): Rgba? = page.resolvedPageColor(document, pageColorOverride)

    fun effectiveTemplate(page: Page): String = page.resolvedTemplate(document)

    fun paperColor(page: Page): Rgba = effectivePageColor(page) ?: palette.paper

    fun drawablePageRange(): IntRange {
        val last = document.pages.lastIndex
        if (verticalScroll) return 0..last
        val rows = rowRanges()
        if (rows.isEmpty()) return 0..last
        return rows[currentRow.coerceIn(0, rows.lastIndex)]
    }

    fun pageIndexAtContent(p: Pt): Int? {
        val drawable = drawablePageRange()
        for (i in pageRects.indices) if (i in drawable && pageRects[i].contains(p)) return i
        return null
    }

    fun pagePointAt(content: Pt): Pair<Int, Pt>? {
        var pi = pageIndexAtContent(content)
        if (pi == null) {
            val drawable = drawablePageRange()
            var bestD = Double.MAX_VALUE
            for (i in pageRects.indices) {
                if (i !in drawable) continue // never target a hidden paginated neighbour
                val d = pageRects[i].distanceTo(content)
                if (d < bestD) {
                    bestD = d
                    pi = i
                }
            }
        }
        val index = pi ?: return null
        if (pageRects.getOrNull(index) == null) return null
        val page = document.pages.getOrNull(index) ?: return null
        val p = toPageSpace(index, content)
        return index to Pt(p.x.coerceIn(0.0, page.width), p.y.coerceIn(0.0, page.height))
    }

    fun currentPageIndex(): Int {
        if (pageRects.isEmpty()) return 0
        if (!verticalScroll) {
            val rows = rowRanges()
            val row = rows[currentRow.coerceIn(0, rows.lastIndex)]
            val cx = viewportToContent(Pt(viewportW / 2.0, viewportH / 2.0)).x
            for (i in row) if (pageRects[i].right + pageGap / 2.0 > cx) return i
            return row.last
        }
        val centerY = viewportToContent(Pt(viewportW / 2.0, viewportH / 2.0)).y
        for (i in pageRects.indices) {
            if (pageRects[i].bottom + pageGap / 2.0 > centerY) return i
        }
        return pageRects.size - 1
    }

    fun isDocumentEndVisible(): Boolean {
        if (pageRects.isEmpty()) return false
        // The last row's lowest edge is contentH - vertMargin whatever the viewing mode.
        return contentToViewport(Pt(0.0, contentH - vertMargin)).y <= viewportH - insetBottom + 1.0
    }

    fun nextPageIndex(from: Int): Int = min(rowOf(from).last + 1, document.pages.lastIndex.coerceAtLeast(0))

    fun prevPageIndex(from: Int): Int = rowOf(max(rowOf(from).first - 1, 0)).first

    fun goToPage(index: Int) {
        if (pageRects.isEmpty()) return
        val i = index.coerceIn(0, pageRects.size - 1)
        if (!verticalScroll) {
            // Paginated: jump the scroll window to the page's row and land at its top.
            currentRow = rowIndexOf(i)
            flipOffsetX = 0.0
            val t = rowTargetScroll(currentRow)
            scrollX = t.x
            scrollY = t.y
            clampScroll()
            return
        }
        // Navigate to the page's whole layout row, so a Double/Cover spread centres as one.
        val row = rowOf(i)
        val top = row.minOf { pageRects[it].top }
        val centerX = (row.minOf { pageRects[it].left } + row.maxOf { pageRects[it].right }) / 2.0
        // Scroll so the page top clears the toolbar with a small gap, so no part of the
        // page is hidden behind the chrome (or centre when the whole document fits vertically).
        scrollY = if (freeMovement && contentH * zoom < clearH) {
            (contentH / 2.0) * zoom - clearCenter().y
        } else {
            (top * zoom - TOP_GAP - insetTop).coerceAtLeast(-insetTop)
        }
        scrollX = centerX * zoom - clearCenter().x
        clampScroll()
    }

    fun keepPageInPlace(page: Page, was: Rect) {
        val i = document.pages.indexOfFirst { it === page }
        val now = pageRects.getOrNull(i) ?: return
        scrollX += (now.left - was.left) * zoom
        scrollY += (now.top - was.top) * zoom
        if (!verticalScroll) currentRow = rowIndexOf(i)
        clampScroll()
    }

    fun landFlip(row: Int) {
        val rows = rowRanges()
        if (row !in rows.indices) return
        val landing = flipLandingScrollY(row)
        goToPage(rows[row].first)
        scrollY = landing
        clampScroll()
        clearSharpViewport()
    }

    fun setZoomAnchored(focusViewport: Pt, newZoom: Double) {
        if (zoomLocked) return
        val z = newZoom.coerceIn(minZoom, maxZoom)
        if (abs(z - zoom) < 1e-9) return
        fitWidthActive = false // an explicit zoom step leaves the fit magnets
        fitHeightActive = false
        val anchor = viewportToContent(focusViewport)
        zoom = z
        scrollX = anchor.x * z - focusViewport.x
        scrollY = anchor.y * z - focusViewport.y
        invalidateCachesForZoom()
        clampScroll()
    }

    class ViewSnapshot(val zoom: Double, val scrollX: Double, val scrollY: Double, val fitWidth: Boolean, val fitHeight: Boolean)

    fun snapshotView(): ViewSnapshot = ViewSnapshot(zoom, scrollX, scrollY, fitWidthActive, fitHeightActive)

    fun restoreView(v: ViewSnapshot) {
        if (abs(v.zoom - zoom) >= 1e-9) {
            zoom = v.zoom
            invalidateCachesForZoom()
        }
        fitWidthActive = v.fitWidth
        fitHeightActive = v.fitHeight
        scrollX = v.scrollX
        scrollY = v.scrollY
        clampScroll()
    }

    fun zoomByStep(zoomIn: Boolean) {
        val factor = if (zoomIn) ZOOM_STEP else 1.0 / ZOOM_STEP
        setZoomAnchored(clearCenter(), zoom * factor)
    }

    fun clampZoomToLimits() {
        val z = zoom.coerceIn(minZoom, maxZoom)
        if (abs(z - zoom) < 1e-9) return
        if (viewportW == 0 || viewportH == 0) {
            zoom = z // not laid out yet; the initial view will place the scroll
            return
        }
        val focus = clearCenter()
        val anchor = viewportToContent(focus)
        zoom = z
        fitWidthActive = false
        fitHeightActive = false
        scrollX = anchor.x * z - focus.x
        scrollY = anchor.y * z - focus.y
        invalidateCachesForZoom()
        clampScroll()
    }

    fun fitWidth() {
        if (zoomLocked || contentW <= 0.0 || viewportW == 0) return
        val cur = currentPageIndex()
        zoom = fitWidthZoom()
        fitWidthActive = true
        fitHeightActive = false
        invalidateCachesForZoom()
        goToPage(cur)
    }

    fun fitHeight() {
        val pages = document.pages
        if (zoomLocked || pages.isEmpty() || viewportH == 0) return
        val cur = currentPageIndex()
        val magnet = fitHeightZoom() // paginated: land exactly where a pinch's height magnet does
        zoom = if (magnet > 0.0) magnet else ((clearH - 60.0) / displayH(pages[cur])).coerceIn(minZoom, maxZoom)
        fitWidthActive = false
        fitHeightActive = magnet > 0.0
        invalidateCachesForZoom()
        goToPage(cur)
    }

    fun fitPage() {
        val pages = document.pages
        if (zoomLocked || pages.isEmpty() || viewportW == 0 || viewportH == 0) return
        val cur = currentPageIndex()
        val page = pages[cur]
        val w = displayW(page) + 2 * sideMargin
        val h = displayH(page) + 2 * vertMargin
        if (w <= 0.0 || h <= 0.0) return
        zoom = min(clearW / w, clearH / h).coerceIn(minZoom, maxZoom)
        fitWidthActive = false
        fitHeightActive = false
        invalidateCachesForZoom()
        goToPage(cur)
    }

    fun fitWidthZoom(): Double {
        if (viewportW == 0) return 0.0
        if (!verticalScroll) {
            val rows = rowRanges()
            if (rows.isEmpty()) return 0.0
            val w = rowBounds(rows[currentRow.coerceIn(0, rows.lastIndex)]).w + 2 * sideMargin
            return if (w <= 0.0) 0.0 else (clearW / w).coerceIn(minZoom, maxZoom)
        }
        if (contentW <= 0.0) return 0.0
        return (clearW / contentW).coerceIn(minZoom, maxZoom)
    }

    fun fitHeightZoom(): Double {
        if (verticalScroll || viewportH == 0) return 0.0
        val rows = rowRanges()
        if (rows.isEmpty()) return 0.0
        val h = rowBounds(rows[currentRow.coerceIn(0, rows.lastIndex)]).h + 2 * vertMargin
        return if (h <= 0.0) 0.0 else (clearH / h).coerceIn(minZoom, maxZoom)
    }

    fun snapZoomToFit(raw: Double): Double {
        if (freeMovement) { // free movement pinches straight past both magnets
            fitWidthActive = false
            fitHeightActive = false
            return raw
        }
        val fitW = fitWidthZoom()
        val fitH = fitHeightZoom()
        val nearW = fitW > 0.0 && abs(raw - fitW) <= fitW * SNAP_TO_FIT_WIDTH
        val nearH = fitH > 0.0 && abs(raw - fitH) <= fitH * SNAP_TO_FIT_WIDTH
        val pickH = nearH && (!nearW || abs(raw - fitH) < abs(raw - fitW))
        fitHeightActive = pickH
        fitWidthActive = nearW && !pickH
        return when {
            pickH -> fitH
            fitWidthActive -> fitW
            else -> raw
        }
    }

    fun reflowFitWidthForResize() {
        if (contentW <= 0.0 || viewportW == 0) return
        if (fitHeightActive && !verticalScroll) {
            val fit = fitHeightZoom()
            if (fit <= 0.0) return
            zoom = fit
            invalidateCachesForZoom()
            clampScroll() // the row window recentres/pins for the new zoom
            return
        }
        if (!fitWidthActive) return
        // Keep the content under the viewport's vertical centre put (don't jump to the page top) and
        // re-centre horizontally; only the width-driven zoom changes.
        val center = clearCenter()
        val centerContentY = viewportToContent(center).y
        zoom = fitWidthZoom()
        scrollX = if (freeVertical()) (contentW / 2.0) * zoom - center.x else minScrollX()
        scrollY = centerContentY * zoom - center.y
        invalidateCachesForZoom()
        clampScroll()
    }

    fun setView(newZoom: Double, sx: Double, sy: Double) {
        zoom = newZoom.coerceIn(minZoom, maxZoom)
        scrollX = sx
        scrollY = sy
        syncCurrentRowToScroll() // paginated: land on the restored row before the clamp
        // A restored view that lands at a fit target should still auto-refit on resize.
        val targetW = fitWidthZoom()
        val targetH = fitHeightZoom()
        fitHeightActive = targetH > 0.0 && abs(zoom - targetH) <= targetH * SNAP_TO_FIT_WIDTH
        fitWidthActive = !fitHeightActive && targetW > 0.0 && abs(zoom - targetW) <= targetW * SNAP_TO_FIT_WIDTH
        invalidateCachesForZoom()
        clampScroll()
    }

    fun resetViewToFitWidth() {
        if (contentW <= 0.0 || viewportW == 0) return
        currentRow = 0 // paginated fit-width targets the first row
        zoom = fitWidthZoom()
        fitWidthActive = true
        fitHeightActive = false
        invalidateCachesForZoom()
        goToPage(0)
    }

    fun establishInitialView() {
        if (viewportW <= 0 || viewportH <= 0) return
        when (val v = pendingInitialView) {
            is InitialView.Restore -> if (v.fitWidth) restoreFitWidth(v) else setView(v.zoom, v.scrollX, v.scrollY)
            else -> resetViewToFitWidth()
        }
        pendingInitialView = null
        didInitialFit = true
    }

    private fun restoreFitWidth(v: InitialView.Restore) {
        val fit = fitWidthZoom()
        if (fit <= 0.0 || v.zoom <= 0.0) return setView(v.zoom, v.scrollX, v.scrollY)
        setView(fit, minScrollX(), v.scrollY * fit / v.zoom)
        fitWidthActive = true
        fitHeightActive = false
        clampScroll()
    }

    private fun across(page: Page): Double = footprint(page).let { if (sidewaysBands) it.h else it.w }

    private fun capRes(page: Page): Double {
        if (viewportW <= 0) return Double.MAX_VALUE
        val pages = document.pages
        val row = indexOfPage[page]?.takeIf { pages.getOrNull(it) === page }?.let { rowOf(it) }
        var w = if (row == null) across(page) else (row.last - row.first) * pageGap
        if (row != null) for (i in row) w += across(pages[i])
        return if (w <= 0.0) Double.MAX_VALUE else viewportW * renderScale / w
    }

    private fun clampedRes(page: Page): Double = min(zoom * renderScale, capRes(page)).coerceAtLeast(0.01)

    private val sidewaysBands: Boolean get() = rotationDeg == 90 || rotationDeg == 270

    private fun PageLayer.fits(page: Page): Boolean =
        grid.cover == footprint(page) && grid.sideways == sidewaysBands &&
            (zoomingInProgress || abs(grid.res - clampedRes(page)) < 1e-6)

    private fun layerFor(store: Layers, page: Page): PageLayer {
        val now = store.now[page]
        if (now != null && now.fits(page)) return now
        val old = store.before[page]
        if (old != null && old.fits(page)) {
            store.now[page] = old
            if (now != null && now.built() > 0) store.before[page] = now else store.before.remove(page)
            return old
        }
        // One layer is kept to draw from meanwhile: whichever of the two holds more.
        if (now != null && now.built() > 0 && (old == null || now.built() >= old.built())) {
            old?.free()
            store.before[page] = now
        } else {
            now?.free()
        }
        val grid = BandGrid(footprint(page), clampedRes(page), sidewaysBands, store.bandPx, store.gutter)
        return PageLayer(grid).also { store.now[page] = it }
    }

    private fun drawable(store: Layers, page: Page): PageLayer? {
        val f = footprint(page)
        val now = store.now[page]
        if (now != null && now.built() > 0) return now.takeIf { it.cover == f }
        return store.before[page]?.takeIf { it.cover == f && it.grid.sideways == sidewaysBands }
    }

    private fun request(store: Layers, page: Page) {
        val layer = layerFor(store, page)
        for (k in layer.bands.indices) if (layer.bands[k]?.stale != false) schedule(store, page, layer, k)
    }

    fun cacheFor(page: Page): PageLayer {
        val layer = layerFor(ink, page)
        for (k in layer.bands.indices) {
            if (layer.bands[k]?.stale == false) continue
            layer.free(k)
            layer.bands[k] = renderInk(page, layer.grid, k, cacheItems(page), includeFlow = !flowLifted)
        }
        return layer
    }

    fun cacheForOrSchedule(page: Page): PageLayer? {
        request(ink, page)
        return drawable(ink, page)
    }

    private fun schedule(store: Layers, page: Page, layer: PageLayer, k: Int, ahead: Boolean = false) {
        val key = BandKey(page, k)
        if (key in store.pending) return
        val gen = store.gen
        val grid = layer.grid
        val build: () -> Band
        if (store !== bg) {
            val items = cacheItems(page, store.part) // snapshot on the UI thread
            if (store.part != null && items.over.isEmpty() && layer.bands[k] == null) {
                layer.bands[k] = Band(null)
                return
            }
            val withFlow = store === ink && !flowLifted // snapshot too; the generation guard discards stale builds
            build = { renderInk(page, grid, k, items, withFlow, sparse = store.part != null) }
        } else {
            val seq = markupSeq // the build reads the markups after this, so it holds every edit up to here
            build = { renderBackground(page, grid, k).also { it.seq = seq } }
        }
        store.pending.add(key)
        if (ahead) prefetching = true
        runAsync {
            val band = build()
            postToMain {
                store.pending.remove(key)
                if (ahead) prefetching = false
                val meanwhile = store.meanwhile.remove(key)
                if (gen == store.gen && store.now[page] === layer) {
                    layer.free(k) // the out-of-date band it replaces
                    layer.bands[k] = band
                    // The build painted from what it read then; a repair since, as a playhead crossing ink, would be lost.
                    meanwhile?.let { repaintBand(store, layer, k, page, it) }
                } else {
                    band.surface?.recycle()
                    // Thrown away for an edit made since, with the band it was to replace still showing: ask again.
                    if (store.now[page] === layer && layer.bands[k]?.stale == true && canRequest(store, page)) schedule(store, page, layer, k)
                }
                // Repaint either way. A build the page outgrew mid-flight (a margin drag bumps the
                // generation on every tick) is discarded here, and the draw loop is what schedules
                // its replacement — but every frame while this one was in flight was turned away by
                // [Layers.pending], so without this the page would sit blank until something else drew.
                onCacheReady?.invoke()
                // Made room for before the next is begun, so builds landing between frames never pile up over the budget.
                if (stamp > 0) prune()
                pump()
            }
        }
    }

    private fun canRequest(store: Layers, page: Page): Boolean {
        if (store === bg) return true
        if (store === ink) return page.layers.entries.size == 1
        val part = requireNotNull(store.part)
        return page.layers.entries.size > 1 && order(page).layers[part.layerId]?.parts?.contains(part) == true && !isPastResolutionCap()
    }

    private fun pump() {
        if (pumping) return
        pumping = true
        try {
            // An inline [runAsync] lands each build before the next is looked for, hence the loop.
            while (!prefetching && !zoomingInProgress) {
                val w = wanted.firstOrNull {
                    it.store.now[it.page] === it.layer && it.layer.bands[it.index]?.stale != false &&
                        BandKey(it.page, it.index) !in it.store.pending && canRequest(it.store, it.page)
                } ?: break
                schedule(w.store, w.page, w.layer, w.index, ahead = true)
            }
        } finally {
            pumping = false
        }
    }

    private class InkItems(val under: List<CanvasItem>, val over: List<CanvasItem>)

    @Volatile
    var fade: InkFade? = null

    fun lightBlackInk(page: Page): Boolean = com.xnotes.core.pal.NightInk.enabled(
        palette.isDark, paperColor(page), pdf = page.pdfPage != null,
    )

    fun inkRenderer(page: Page?, renderer: Renderer): Renderer =
        if (page != null && lightBlackInk(page)) com.xnotes.core.pal.NightInkRenderer(renderer) else renderer

    var paintLayerPreview: ((Page, Renderer) -> Unit)? = null

    fun paintItem(item: CanvasItem, target: Renderer, page: Page) {
        val r = inkRenderer(page, target)
        val f = fade
        if (f == null || !f.fades(item)) return item.paint(r)
        r.saveLayerAlpha(item.paintBounds(), InkFade.ALPHA)
        item.paint(r)
        r.restore()
    }

    private fun cacheItems(page: Page, part: InkPart? = null): InkItems {
        if (part != null) {
            val items = order(page).layers[part.layerId]?.itemsFor(part).orEmpty()
            return InkItems(emptyList(), items.filterNot { isLiftedItem(it) || it.isHighlighterInk() })
        }
        val visible = page.visibleItems
        val n = PageLayers.underText(visible)
        val under = if (flowLifted) emptyList() else visible.subList(0, n).filter { !isLiftedItem(it) }
        val over = visible.subList(n, visible.size).filter { !isLiftedItem(it) && !it.isHighlighterInk() }
        return InkItems(under, over)
    }

    private fun renderInk(page: Page, grid: BandGrid, k: Int, items: InkItems, includeFlow: Boolean, sparse: Boolean = false): Band {
        val held = grid.held(k)
        if (sparse && items.over.none { it.paintBounds().intersects(held) }) {
            noteGeometryBuilt(page) // computing the bounds of an off-band stroke can build its ribbon
            return Band(null)
        }
        val surface = surfaceFactory.create(grid.surfaceW(k), grid.surfaceH(k), 1.0)
        surface.fill(TRANSPARENT)
        val r = inkRenderer(page, surface.renderer())
        grid.enter(r, k) // the grid covers the margins, so page space starts inset
        val f = fade
        InkFade.paint(items.under, r, f, { it.paintBounds().intersects(held) }) { it.paint(r) }
        if (includeFlow) paintFlow?.invoke(page, r, held)
        InkFade.paint(items.over, r, f, { it.paintBounds().intersects(held) }) { it.paint(r) }
        noteGeometryBuilt(page)
        return Band(surface)
    }

    fun noteGeometryBuilt(page: Page) {
        synchronized(geomPages) { geomPages.add(page) }
    }

    fun releaseGeometryExcept(keep: Set<Page>) {
        synchronized(geomPages) {
            if (geomPages.isEmpty()) return
            val it = geomPages.iterator()
            while (it.hasNext()) {
                val page = it.next()
                if (page in keep) continue
                for (item in page.items) if (item is Stroke) item.releaseGeometry()
                it.remove()
            }
        }
    }

    fun highlighterCacheFor(stroke: Stroke, page: Page): HighlighterCacheEntry {
        val res = clampedRes(page)
        val g = stroke.geometry()
        val opaque = stroke.renderColor.withAlpha(255)
        val existing = hlCaches[stroke]
        if (existing != null && existing.geom === g && existing.opaque == opaque && existing.cuts === stroke.cuts &&
            (zoomingInProgress || abs(existing.res - res) < 1e-6)
        ) {
            return existing
        }
        existing?.surface?.recycle()
        return buildHighlighter(stroke, res, g, opaque).also { hlCaches[stroke] = it }
    }

    private fun buildHighlighter(stroke: Stroke, res: Double, g: StrokeGeometry, opaque: Rgba): HighlighterCacheEntry {
        val cover = stroke.bounds().outset(HL_PAD)
        val w = ceil(cover.w * res).toInt().coerceAtLeast(1)
        val h = ceil(cover.h * res).toInt().coerceAtLeast(1)
        val surface = surfaceFactory.create(w, h, 1.0)
        surface.fill(TRANSPARENT)
        val r = surface.renderer()
        r.scale(res, res)
        r.translate(-cover.left, -cover.top)
        stroke.paintHighlighterRibbon(r)
        return HighlighterCacheEntry(surface, res, g, opaque, cover, stroke.cuts)
    }

    fun hasPageBackground(page: Page): Boolean =
        paintPageBackground != null &&
            (page.pdfPage != null || effectiveTemplate(page) != PageTemplates.NONE || page.markups.isNotEmpty())

    fun backgroundFor(page: Page): PageLayer? {
        if (!hasPageBackground(page)) return null
        val layer = layerFor(bg, page)
        for (k in layer.bands.indices) {
            if (layer.bands[k]?.stale == false) continue
            layer.free(k)
            layer.bands[k] = renderBackground(page, layer.grid, k).also { it.seq = markupSeq }
        }
        return layer
    }

    fun backgroundForOrSchedule(page: Page): PageLayer? {
        if (!hasPageBackground(page)) return null
        request(bg, page)
        return drawable(bg, page)
    }

    private fun renderBackground(page: Page, grid: BandGrid, k: Int): Band {
        val surface = surfaceFactory.create(grid.surfaceW(k), grid.surfaceH(k), 1.0)
        surface.fill(TRANSPARENT)
        val r = surface.renderer()
        grid.enter(r, k)
        paintPageBackground?.invoke(page, r, grid.res, grid.held(k))
        return Band(surface)
    }

    fun drawInk(r: Renderer, page: Page, seen: Rect) = drawLayer(ink, r, page, seen)

    internal fun drawUserLayers(
        r: Renderer, page: Page, seen: Rect, room: RoomView? = null,
        clipOut: (List<List<Pt>>) -> Unit,
    ) {
        val order = order(page)
        val live = isPastResolutionCap()
        val painter = inkRenderer(page, r)
        for (layer in order.layers.values) {
            if (live) {
                drawThroughRoom(r, room, seen) { region ->
                    for (i in maxOf(0, order.under - layer.start) until layer.items.size) {
                        val item = layer.items[i]
                        if (!isLiftedItem(item) && item.paintBounds().intersects(region)) paintItem(item, r, page)
                    }
                }
                if (room?.live == true) for (item in room.anchored) {
                    if (item.layerId == layer.id && item !in order.underText && item.paintBounds().intersects(seen))
                        paintItem(item, r, page)
                }
            } else {
                for (part in layer.parts) drawUserPart(r, page, seen, layer, part, room)
                drawThroughRoom(r, room, seen) { region ->
                    for (i in layer.highlighters) drawHighlighter(r, page, order.visible, layer.start + i, region, clipOut)
                }
            }
            if (layer.id == page.layers.activeId) paintLayerPreview?.invoke(page, painter)
        }
        if (live) noteGeometryBuilt(page)
    }

    private fun drawUserPart(r: Renderer, page: Page, seen: Rect, layer: UserLayerInk.Layer, part: InkPart, room: RoomView?) {
        val store = storeFor(part)
        if (room == null) return drawLayer(store, r, page, seen)
        val old = if (room.live) null else roomLayer(store, page, room, seen)
        if (old != null) room.drawCut(r, seen) { drawBands(r, old, it) }
        else drawThroughRoom(r, room, seen) { drawLayer(store, r, page, it) }

        // Anchors were lifted out of the old pixels. The resized bands already include them.
        val items = layer.itemsFor(part)
        fun anchors(region: Rect) {
            for (item in room.anchored) {
                if (item in items && (room.live || !item.isHighlighterInk()) && item.paintBounds().intersects(region))
                    paintItem(item, r, page)
            }
        }
        if (room.live || old != null) anchors(seen)
        else if (room.anchored.isNotEmpty()) store.now[page]?.let { current ->
            for (k in current.grid.meeting(seen)) if (current.bands[k] == null) {
                val stripe = current.grid.shown(k)
                r.withSave { r.clipRect(stripe); anchors(stripe) }
            }
        }
    }

    fun drawBackground(r: Renderer, page: Page, seen: Rect) {
        if (hasPageBackground(page)) drawLayer(bg, r, page, seen)
    }

    private fun drawLayer(store: Layers, r: Renderer, page: Page, seen: Rect) {
        val layer = layerFor(store, page)
        val g = layer.grid
        val old = store.before[page]?.takeIf { it.cover == g.cover && it.grid.sideways == g.sideways }
        for (k in g.meeting(seen)) {
            if (layer.bands[k]?.stale != false) schedule(store, page, layer, k)
            val band = layer.bands[k]
            if (band != null) {
                band.surface?.let { r.drawRaster(it, g.shown(k), g.source(k)) }
            } else if (old != null) {
                r.save()
                r.clipRect(g.shown(k))
                drawBands(r, old, seen)
                r.restore()
            }
        }
    }

    fun drawBands(r: Renderer, layer: PageLayer, seen: Rect? = null) {
        val g = layer.grid
        for (k in if (seen == null) layer.bands.indices else g.meeting(seen)) {
            layer.bands[k]?.surface?.let { r.drawRaster(it, g.shown(k), g.source(k)) }
        }
    }

    fun askFor(page: Page, seen: Rect) {
        if (page.layers.entries.size == 1 || !isPastResolutionCap())
            for (store in inkStores(page)) askFor(store, page, seen)
        if (hasPageBackground(page)) askFor(bg, page, seen)
    }

    private fun askFor(store: Layers, page: Page, seen: Rect) {
        val layer = layerFor(store, page)
        for (k in layer.grid.meeting(seen)) if (layer.bands[k]?.stale != false) schedule(store, page, layer, k)
    }

    private var markupSeq = 0

    private class Unbaked(val seq: Int, val markup: TextMarkup)

    private val unbaked = HashMap<Page, MutableList<Unbaked>>()

    private var sharpAgain = false

    fun rebakeBackground(page: Page, added: List<TextMarkup>) {
        backgroundRevision++
        val seq = ++markupSeq
        if (added.isNotEmpty()) unbaked.getOrPut(page) { ArrayList() }.addAll(added.map { Unbaked(seq, it) })
        // A build under way may have read the markups before the edit.
        bg.gen++
        if (pendingSharp) sharpAgain = true else if (sharpFrame?.gen == sharpGen) requestSharpViewport()
        val layer = bg.now[page] ?: return
        for (band in layer.bands) band?.stale = true
        askAgain(bg, page, layer)
    }

    private fun askAgain(store: Layers, page: Page, layer: PageLayer) {
        if (!layer.fits(page) || !canRequest(store, page)) return // the draw loop begins a layer anew
        val seen = seenOf(page)
        if (seen != null) for (k in layer.grid.meeting(seen)) if (layer.bands[k]?.stale == true) schedule(store, page, layer, k)
        pump()
    }

    private fun heldSeq(page: Page): Int {
        val layer = bg.now[page]?.takeIf { it.cover == footprint(page) } ?: return 0
        val seen = seenOf(page)
        var held = Int.MAX_VALUE
        for (k in if (seen == null) layer.bands.indices else layer.grid.meeting(seen)) {
            layer.bands[k]?.let { held = min(held, it.seq) }
        }
        return if (held == Int.MAX_VALUE) 0 else held
    }

    fun unbakedMarkups(page: Page): List<TextMarkup> {
        val list = unbaked[page] ?: return emptyList()
        var held = heldSeq(page)
        val frame = sharpFrame
        if (frame != null && frame.gen == sharpGen && isPastResolutionCap()) held = min(held, frame.seq)
        val now = page.markups
        list.removeAll { u -> u.seq <= held || now.none { it === u.markup } }
        if (list.isEmpty()) unbaked.remove(page)
        return list.map { it.markup }
    }

    fun appendToCache(page: Page, item: CanvasItem) {
        val store = if (page.layers.entries.size > 1) {
            orders.remove(page)
            if (!page.layers.visible(item)) {
                forgetObsoleteInk(page, dropHidden = true)
                return
            }
            if (item.isHighlighterInk() || isLiftedItem(item)) return
            val id = item.layerId ?: DrawingLayers.DEFAULT
            val part = if (item is ShapeItem && item.isFill) {
                val layer = order(page).layers.getValue(id)
                if (item in layer.items.subList(0, layer.prefix)) {
                    if (!layer.cacheFills) {
                        userStores[layer.fills]?.drop(page)
                        return
                    }
                    layer.fills
                } else layer.body
            } else InkPart(id)
            userStores[part] ?: return
        } else {
            if (item.isHighlighterInk()) return
            appendToSharpInk(page, item)
            if (pendingSharp) pendingSharpEdits.add(page to item.paintBounds().outset(SHARP_EDIT_PAD))
            ink
        }
        val bounds = item.paintBounds()
        store.now[page]?.let { appendTo(store, it, page, item, bounds) }
        store.before[page]?.let { appendTo(store, it, page, item, bounds) }
    }

    private fun appendTo(store: Layers, layer: PageLayer, page: Page, item: CanvasItem, bounds: Rect) {
        val g = layer.grid
        for (k in g.meeting(bounds, held = true)) {
            layer.bands[k]?.let { band ->
                if (!bounds.intersects(g.held(k))) return@let
                val surface = band.surface ?: surfaceFactory.create(g.surfaceW(k), g.surfaceH(k), 1.0).also {
                    it.fill(TRANSPARENT)
                    layer.bands[k] = Band(it).apply { stale = band.stale }
                }
                val r = surface.renderer()
                r.save()
                g.enter(r, k)
                paintItem(item, r, page)
                r.restore()
            }
            noteMeanwhile(store, page, k, bounds)
        }
    }

    private fun noteMeanwhile(store: Layers, page: Page, k: Int, rect: Rect) {
        val key = BandKey(page, k)
        if (key in store.pending) store.meanwhile[key] = store.meanwhile[key]?.union(rect) ?: rect
    }

    fun repairRegion(page: Page, dirtyRect: Rect): Boolean {
        repairSharpInk(page, dirtyRect) // erase from the sharp ink layer in place, no re-render
        if (pendingSharp) pendingSharpEdits.add(page to dirtyRect)
        val rect = repairBounds(page, dirtyRect)
        var held = false
        for (store in heldInkStores(page)) {
            store.now[page]?.let { repaintLayer(store, it, page, rect); held = true }
            store.before[page]?.let { repaintLayer(store, it, page, rect) }
        }
        return held
    }

    // Removing the first non-fill in a layer can move surviving fills between its two parts,
    // even when those fills are outside the erased region.
    private fun repairBounds(page: Page, dirty: Rect): Rect {
        val old = orders.remove(page)
        if (old == null && userStores.isEmpty()) return dirty
        forgetObsoleteInk(page, dropHidden = true)
        if (old == null) return dirty
        if (page.layers.entries.size == 1) return dirty
        val current = order(page)
        var rect = dirty
        for ((id, layer) in current.layers) {
            val before = old.layers[id] ?: continue
            if (before.prefix == 0 && layer.prefix == 0) continue
            val previous = before.items.take(before.prefix).toSet()
            val next = layer.items.take(layer.prefix).toSet()
            for (item in previous - next) rect = rect.union(item.paintBounds())
            for (item in next - previous) rect = rect.union(item.paintBounds())
        }
        return rect
    }

    private fun repaintLayer(store: Layers, layer: PageLayer, page: Page, rect: Rect) {
        for (k in layer.grid.meeting(rect, held = true)) {
            if (layer.bands[k] != null) repaintBand(store, layer, k, page, rect)
            noteMeanwhile(store, page, k, rect)
        }
    }

    private fun repaintBand(store: Layers, layer: PageLayer, k: Int, page: Page, rect: Rect) {
        val grid = layer.grid
        val band = layer.bands[k] ?: return
        val items = store.part?.let { cacheItems(page, it) }
        val held = grid.held(k)
        if (items != null && (band.surface == null || items.over.none { it.paintBounds().intersects(held) })) {
            layer.free(k)
            layer.bands[k] = renderInk(page, grid, k, items, includeFlow = false, sparse = true)
            return
        }
        val r = requireNotNull(band.surface).renderer()
        r.save()
        grid.enter(r, k)
        r.clipRect(rect)
        r.clear()
        if (items == null) paintInk(page, r, rect) else {
            val painter = inkRenderer(page, r)
            InkFade.paint(items.over, painter, fade, { it.paintBounds().intersects(rect) && it.paintBounds().intersects(held) }) { it.paint(painter) }
        }
        r.restore()
        noteGeometryBuilt(page) // a repaint builds ribbons too, on a page that may be out of reach by now
    }

    private fun paintInk(page: Page, target: Renderer, region: Rect) {
        val r = inkRenderer(page, target)
        val visible = page.visibleItems
        val n = PageLayers.underText(visible)
        val f = fade
        if (!flowLifted) {
            InkFade.paint(visible.subList(0, n), r, f, { !isLiftedItem(it) && it.paintBounds().intersects(region) }) { it.paint(r) }
            paintFlow?.invoke(page, r, region)
        }
        InkFade.paint(visible.subList(n, visible.size), r, f, {
            !isLiftedItem(it) && !it.isHighlighterInk() && it.paintBounds().intersects(region)
        }) { it.paint(r) }
    }

    fun paintUnderText(page: Page, target: Renderer, region: Rect) {
        val r = inkRenderer(page, target)
        val multi = page.layers.entries.size > 1
        if (!flowLifted && !multi) return
        val fills = if (multi) order(page).underText else page.visibleItems.let { it.subList(0, PageLayers.underText(it)) }
        InkFade.paint(fills, r, fade, { !isLiftedItem(it) && it.paintBounds().intersects(region) }) { it.paint(r) }
    }

    fun isUnderText(page: Page, item: CanvasItem): Boolean {
        if (page.layers.entries.size > 1) return item in order(page).underText
        val visible = page.visibleItems
        val n = PageLayers.underText(visible)
        for (i in 0 until n) if (visible[i] === item) return true
        return false
    }

    var paintLiftedUnderText: ((page: Page, r: Renderer) -> Unit)? = null

    fun invalidatePage(page: Page) {
        ink.drop(page)
        for (store in userStores.values) store.drop(page)
        orders.remove(page)
        if (roomView?.page === page && roomView?.live == false) roomView = null
        ink.gen++
        sharpGen++
    }

    fun invalidatePaper() {
        sharpGen++
    }

    var backgroundRevision: Long = 0
        private set

    fun invalidateBackground(page: Page) {
        backgroundRevision++
        bg.drop(page)
        bg.gen++
        sharpGen++
    }

    fun invalidateAllBackgrounds() {
        backgroundRevision++
        bg.clear()
        bg.gen++
        sharpGen++
    }

    fun invalidatePageGeometry() {
        for (store in stores) store.gen++
        sharpGen++
    }

    fun invalidateAllCaches() {
        backgroundRevision++
        roomView = null
        for (store in stores) {
            store.clear()
            store.gen++
        }
        userStores.clear()
        orders.clear()
        unbaked.clear()
        for (entry in hlCaches.values) entry.surface.recycle()
        hlCaches.clear()
        wetInk.clear()
        sharpGen++
    }

    private val wetInk = WetInkCache(surfaceFactory)

    fun paintLiveStroke(target: Renderer, stroke: Stroke, page: Page? = null) {
        val r = inkRenderer(page, target)
        val res = (zoom * renderScale).coerceAtLeast(0.01)
        val cap = 2L * max(viewportW, 1) * max(viewportH, 1)
        if (!wetInk.paint(r, stroke, res, cap)) stroke.paint(r)
    }

    fun refreshAllInk() {
        refreshInk((ink.now.keys + userStores.values.flatMap { it.now.keys } + orders.keys).toSet())
    }

    private fun invalidateInkBuilds(pages: Collection<Page>) {
        ink.gen++
        for (store in userStores.values) if (pages.any { it in store.now }) store.gen++
    }

    fun refreshInk(pages: Collection<Page>) {
        invalidateInkBuilds(pages)
        sharpGen++
        for (page in pages) {
            orders.remove(page)
            forgetObsoleteInk(page, dropHidden = true)
            for (store in heldInkStores(page)) {
                staleInk(store, page, null)
            }
        }
    }

    fun layerStackChanged(page: Page) {
        orders.remove(page)
        wanted = wanted.filterNot { it.page === page && it.store !== bg }
        forgetObsoleteInk(page, dropHidden = false)
        if (page.layers.entries.size == 1) refreshInk(listOf(page)) else sharpGen++
    }

    private fun staleInk(store: Layers, page: Page, rect: Rect?) {
        store.before[page]?.let { old ->
            for (k in if (rect == null) old.bands.indices else old.grid.meeting(rect, held = true)) old.bands[k]?.stale = true
        }
        val layer = store.now[page] ?: return
        for (k in if (rect == null) layer.bands.indices else layer.grid.meeting(rect, held = true)) layer.bands[k]?.stale = true
        askAgain(store, page, layer)
    }

    fun refreshInkRegions(regions: Map<Page, Rect>) {
        if (regions.isEmpty()) return
        invalidateInkBuilds(regions.keys)
        for ((page, rect) in regions) {
            val padded = rect.outset(SHARP_EDIT_PAD)
            repairSharpInk(page, padded)
            if (pendingSharp) pendingSharpEdits.add(page to padded)
            val dirty = repairBounds(page, padded)
            for (store in heldInkStores(page)) {
                staleInk(store, page, dirty)
            }
        }
    }

    fun repairInkRegions(regions: List<Pair<Page, Rect>>) {
        if (regions.isNotEmpty()) {
            val byPage = LinkedHashMap<Page, Rect>()
            for ((page, rect) in regions) {
                byPage[page] = byPage[page]?.union(rect) ?: rect
            }
            for ((page, rect) in byPage) repairRegion(page, rect.outset(SHARP_EDIT_PAD))
        }
        ink.gen++
    }

    fun invalidateCachesForZoom() {
        for (store in stores) store.gen++
    }

    fun inkLayer(page: Page): PageLayer? = ink.now[page]

    fun backgroundLayer(page: Page): PageLayer? = bg.now[page]

    fun wantedPages(): List<Page> = wanted.map { it.page }.distinct()

    private fun distance(i: Int, grid: BandGrid, k: Int, view: Rect): Double {
        val at = fromPageSpaceRect(i, grid.onPage(k))
        val dx = max(max(view.left - at.right, at.left - view.right), 0.0)
        val dy = max(max(view.top - at.bottom, at.top - view.bottom), 0.0)
        // To an eighth of a pixel, so two bands as far off as each other tie whatever the rounding on the way here.
        return Math.round(max(dx, dy) * zoom * 8.0) / 8.0
    }

    private fun plan(visibleUncached: MutableSet<Page>): List<Want>? {
        val pages = document.pages
        val rows = rowRanges()
        val pastCap by lazy { isPastResolutionCap() }
        if (rows.isEmpty() || pageRects.size != pages.size || viewportW <= 0 || viewportH <= 0) return null
        stamp++
        val view = visibleContentRect()
        val fill = (cacheBudget() * FILL_SHARE).toLong()
        val wants = ArrayList<Want>()
        fun wantRow(row: IntRange, view: Rect, extra: Double) {
            for (i in row) {
                val page = document.pages[i]
                val inkLayers = if (page.layers.entries.size == 1 || !pastCap) inkStores(page) else emptyList()
                if (inkLayers.isEmpty() && extra == 0.0 && pageRects[i].intersects(view)) visibleUncached.add(page)
                for (store in if (hasPageBackground(page)) listOf(bg) + inkLayers else inkLayers) {
                    val layer = layerFor(store, page)
                    val g = layer.grid
                    for (k in 0 until g.count) {
                        val band = layer.bands[k]
                        val bytes = if (band != null && band.surface == null && !band.stale) 0 else g.bytes(k)
                        wants += Want(store, page, layer, k, distance(i, g, k, view) + extra, bytes)
                    }
                }
            }
        }
        if (verticalScroll) {
            fun top(r: Int) = rows[r].minOf { pageRects[it].top }
            fun bottom(r: Int) = rows[r].maxOf { pageRects[it].bottom }
            // Rows on screen are first..last (last = first - 1 when the view sits in a gap).
            var first = 0
            while (first < rows.size && bottom(first) < view.top) first++
            var last = rows.lastIndex
            while (last >= 0 && top(last) > view.bottom) last--
            for (r in first..last) wantRow(rows[r], view, 0.0)
            var lo = first - 1
            var hi = last + 1
            while (lo >= 0 || hi <= rows.lastIndex) {
                val below = if (hi <= rows.lastIndex) (top(hi) - view.bottom) * zoom else Double.MAX_VALUE
                val above = if (lo >= 0) (view.top - bottom(lo)) * zoom else Double.MAX_VALUE
                // A row further out holds only bands further out: stop once the nearer ones take the share.
                val reach = min(below, above)
                if (wants.sumOf { if (it.distance <= reach) it.bytes else 0L } >= fill) break
                if (below <= above) wantRow(rows[hi++], view, 0.0) else wantRow(rows[lo--], view, 0.0)
            }
        } else {
            val shown = currentRow.coerceIn(0, rows.lastIndex)
            wantRow(rows[shown], view, 0.0)
            for (r in intArrayOf(shown + 1, shown - 1)) {
                if (r !in rows.indices) continue
                // Where a turn to it lands, and a screen further off than the row shown.
                val landing = visibleFor(rowTargetScroll(r).x, flipLandingScrollY(r), zoom)
                wantRow(rows[r], landing, viewportH.toDouble())
            }
        }
        wants.sortBy { it.distance }
        var held = 0L
        var n = 0
        while (n < wants.size && (wants[n].distance <= 0.0 || held + wants[n].bytes <= fill)) held += wants[n++].bytes
        for (k in 0 until n) wants[k].let { it.layer.wantedAt[it.index] = stamp }
        return if (n == wants.size) wants else ArrayList(wants.subList(0, n))
    }

    fun prefetchAndPrune() {
        val visibleUncached = HashSet<Page>()
        wanted = plan(visibleUncached) ?: return
        val wantedPages = wanted.mapTo(HashSet()) { it.page }
        near = if (visibleUncached.isEmpty()) wantedPages else wantedPages + visibleUncached
        prune(wantedPages)
        if (!zoomingInProgress) {
            pump()
            prefetchMath?.let { fetch -> for (page in near) fetch(page, zoom) }
        }
    }

    private class Spare(val layer: PageLayer, val index: Int, val distance: Double, val bytes: Long)

    private fun prune(wantedPages: Set<Page>? = null) {
        val unfinished = HashSet<PageLayer>()
        for (w in wanted) if (w.layer.bands[w.index] == null) unfinished += w.layer
        var total = 0L
        for (store in stores) {
            for (map in arrayOf(store.now, store.before)) {
                val each = map.entries.iterator()
                while (each.hasNext()) {
                    val (page, layer) = each.next()
                    val done = map === store.before && store.now[page]?.let { it !in unfinished } ?: true
                    val part = store.part
                    val unused = part != null && (page.layers.entries.size == 1 ||
                        page.layers.entries.none { it.id == part.layerId && it.visible } ||
                        (wantedPages != null && (page !in wantedPages || (part.leadingFills && order(page).layers[part.layerId]?.cacheFills != true))))
                    if (done || unused || page !in indexOfPage || (store === ink && page.layers.entries.size > 1)) {
                        layer.free()
                        each.remove()
                        continue
                    }
                    var keep = false
                    for (k in layer.bands.indices) {
                        val wantedNow = layer.wantedAt[k] == stamp
                        val band = layer.bands[k]
                        if (band != null && band.stale && !wantedNow && map === store.now) layer.free(k)
                        else if (band?.surface != null) total += layer.grid.bytes(k)
                        if (wantedNow || layer.bands[k] != null) keep = true
                    }
                    if (!keep) each.remove()
                }
            }
        }
        val budget = cacheBudget()
        if (total > budget) {
            val view = visibleContentRect()
            val spare = ArrayList<Spare>()
            for (store in stores) for (map in arrayOf(store.now, store.before)) for ((page, layer) in map) {
                val i = indexOfPage[page] ?: continue
                for (k in layer.bands.indices) {
                    if (layer.bands[k]?.surface == null || layer.wantedAt[k] == stamp) continue
                    spare += Spare(layer, k, distance(i, layer.grid, k, view), layer.grid.bytes(k))
                }
            }
            spare.sortByDescending { it.distance }
            for (s in spare) {
                if (total <= budget || s.distance <= 0.0) break
                s.layer.free(s.index)
                total -= s.bytes
            }
        }
        if (wantedPages != null) {
            userStores.entries.removeAll { (_, store) -> store.now.isEmpty() && store.before.isEmpty() }
            orders.keys.retainAll(near)
        }
        if (hlCaches.isNotEmpty()) {
            val keep = HashSet<Stroke>()
            for (p in near) {
                if (p.layers.entries.size == 1) {
                    for (item in p.visibleItems) if (item is Stroke && item.isHighlighterInk()) keep.add(item)
                } else {
                    for (layer in order(p).layers.values) for (i in layer.highlighters) keep.add(layer.items[i] as Stroke)
                }
            }
            val each = hlCaches.entries.iterator()
            while (each.hasNext()) {
                val (stroke, entry) = each.next()
                if (stroke in keep) continue
                entry.surface.recycle()
                each.remove()
            }
        }
        releaseGeometryExcept(near)
    }

    fun visiblePageRange(): IntRange? {
        val visible = visibleContentRect()
        val drawable = drawablePageRange()
        var first = -1
        var last = -1
        for (i in pageRects.indices) {
            if (i !in drawable) continue
            val pr = pageRects.getOrNull(i) ?: continue
            if (!pr.intersects(visible)) continue
            if (first < 0) first = i
            last = i
        }
        return if (first < 0) null else first..last
    }

    fun isPastResolutionCap(): Boolean {
        val target = zoom * renderScale
        val visible = visibleContentRect()
        for (i in pageRects.indices) {
            val pr = pageRects.getOrNull(i) ?: continue
            if (!pr.intersects(visible)) continue
            val page = document.pages.getOrNull(i) ?: continue
            if (target > capRes(page) * (1 + 1e-9)) return true
        }
        return false
    }

    class SharpBlit(val base: RasterSurface, val ink: RasterSurface, val scale: Double, val dx: Double, val dy: Double)

    fun sharpViewportBlit(): SharpBlit? {
        val f = sharpFrame ?: return null
        // A viewport raster holds complete pixels, including paper/background. Unlike the
        // per-page caches it cannot be re-used on a different paginated row: otherwise the
        // previous page is drawn across the new one until its fresh sharp frame finishes.
        if (f.gen != sharpGen || pageFlipAnimating || (!verticalScroll && (flipOffsetX != 0.0 || f.row != currentRow))) return null
        val scale = zoom / f.z
        val o = origin() // live origin, incl. overscroll lift, so the sharp page rides the pull too
        val o0 = originFor(f.sx, f.sy, f.z)
        // Surface pixel p maps to screen scale*p + (o - scale*o0).
        return SharpBlit(f.base, f.ink, scale, o.x - scale * o0.x, o.y - scale * o0.y)
    }

    fun clearSharpViewport() {
        sharpFrame = null
    }

    fun requestSharpViewport() {
        if (pendingSharp || zoomingInProgress || pageFlipAnimating || (!verticalScroll && flipOffsetX != 0.0) ||
            viewportW <= 0 || viewportH <= 0) return
        if (!isPastResolutionCap()) return
        val gen = sharpGen
        val row = currentRow
        val sx = scrollX
        val sy = scrollY
        val z = zoom
        val vw = viewportW
        val vh = viewportH
        val res = z * renderScale
        val o = originFor(sx, sy, z)
        val visible = visibleFor(sx, sy, z)
        val bg = palette.desk
        // Snapshot the visible pages and their items on the UI thread.
        val drawable = drawablePageRange()
        val draws = ArrayList<SharpPageSnap>()
        for (i in document.pages.indices) {
            if (i !in drawable) continue
            val pr = pageRects.getOrNull(i) ?: continue
            if (!pr.intersects(visible)) continue
            val page = document.pages[i]
            if (page.layers.entries.size > 1) return
            // The visible slice in page-local display coords, mapped to page space for the painters.
            val displayRegion = Rect.fromPoints(
                Pt(max(pr.left, visible.left) - pr.left, max(pr.top, visible.top) - pr.top),
                Pt(min(pr.right, visible.right) - pr.left, min(pr.bottom, visible.bottom) - pr.top),
            )
            draws.add(SharpPageSnap(page, pr, cacheItems(page), displayRectToPage(page, displayRegion), i))
        }
        if (draws.isEmpty()) return
        pendingSharp = true
        pendingSharpEdits.clear()
        val seq = markupSeq
        val withFlow = !flowLifted // snapshot; a session toggle bumps sharpGen and discards this
        runAsync {
            val base = surfaceFactory.create(vw, vh, 1.0).also { it.fill(bg) }
            val ink = surfaceFactory.create(vw, vh, 1.0).also { it.fill(TRANSPARENT) }
            renderSharpFrame(base, ink, o, z, res, draws, withFlow)
            postToMain {
                pendingSharp = false
                if (gen == sharpGen && row == currentRow && !pageFlipAnimating &&
                    sx == scrollX && sy == scrollY && z == zoom
                ) {
                    sharpFrame = SharpFrame(base, ink, sx, sy, z, gen, row, seq)
                    // Replay edits committed during the build; the item snapshot predates them.
                    for ((p, rect) in pendingSharpEdits) repairSharpInk(p, rect)
                    onCacheReady?.invoke()
                }
                pendingSharpEdits.clear()
                if (sharpAgain) {
                    sharpAgain = false
                    requestSharpViewport()
                }
            }
        }
    }

    private fun renderSharpFrame(
        base: RasterSurface,
        ink: RasterSurface,
        o: Pt,
        z: Double,
        res: Double,
        draws: List<SharpPageSnap>,
        withFlow: Boolean = !flowLifted,
    ) {
        val rb = base.renderer()
        rb.translate(o.x, o.y)
        rb.scale(z, z)
        val ri = ink.renderer()
        ri.translate(o.x, o.y)
        ri.scale(z, z)
        for (d in draws) {
            fillPaper(rb, d.page, d.pr, d.page)
            rb.save()
            rb.clipRect(d.pr)
            rb.translate(d.pr.left, d.pr.top)
            applyPageTransform(rb, d.page)
            if (paintPageBackground != null && d.region.w > 0.0 && d.region.h > 0.0) {
                paintPageBackground?.invoke(d.page, rb, res, d.region)
            }
            rb.restore()
            ri.save()
            ri.clipRect(d.pr)
            ri.translate(d.pr.left, d.pr.top)
            applyPageTransform(ri, d.page)
            val f = fade
            val inkPainter = inkRenderer(d.page, ri)
            InkFade.paint(d.items.under, inkPainter, f) { it.paint(inkPainter) }
            if (withFlow && d.region.w > 0.0 && d.region.h > 0.0) {
                paintFlow?.invoke(d.page, ri, d.region)
            }
            InkFade.paint(d.items.over, inkPainter, f) { it.paint(inkPainter) }
            ri.restore()
        }
    }

    private fun appendToSharpInk(page: Page, item: CanvasItem) {
        val f = sharpFrame ?: return
        val idx = document.pages.indexOf(page)
        val pr = pageRects.getOrNull(idx) ?: return
        val o0 = originFor(f.sx, f.sy, f.z)
        val r = f.ink.renderer()
        r.save()
        r.translate(o0.x, o0.y)
        r.scale(f.z, f.z)
        r.clipRect(pr)
        r.translate(pr.left, pr.top)
        applyPageTransform(r, page)
        paintItem(item, r, page)
        r.restore()
    }

    private fun repairSharpInk(page: Page, dirtyRect: Rect) {
        val f = sharpFrame ?: return
        val idx = document.pages.indexOf(page)
        val pr = pageRects.getOrNull(idx) ?: return
        val o0 = originFor(f.sx, f.sy, f.z)
        val r = f.ink.renderer()
        r.save()
        r.translate(o0.x, o0.y)
        r.scale(f.z, f.z)
        r.clipRect(pr)
        r.translate(pr.left, pr.top)
        applyPageTransform(r, page)
        r.clipRect(dirtyRect)
        r.clear()
        paintInk(page, r, dirtyRect)
        r.restore()
    }

    internal fun originFor(sx: Double, sy: Double, z: Double): Pt {
        val cw = contentW * z
        val ch = contentH * z
        val ox = if (!verticalScroll || freeMovement || cw >= clearW) -sx else insetLeft + (clearW - cw) / 2.0
        val oy = if (!verticalScroll || freeMovement || ch >= clearH) -sy else insetTop + (clearH - ch) / 2.0
        return Pt(ox, oy)
    }

    private fun visibleFor(sx: Double, sy: Double, z: Double): Rect {
        val o = originFor(sx, sy, z)
        return Rect.fromPoints(
            Pt(-o.x / z, -o.y / z),
            Pt((viewportW - o.x) / z, (viewportH - o.y) / z),
        )
    }

    class LayerSnapshot(val bytes: Long, val above: Double, val below: Double)

    class CacheSnapshot(val ink: LayerSnapshot, val background: LayerSnapshot, val bytes: Long, val budget: Long)

    fun cacheSnapshot(): CacheSnapshot {
        fun bytes(store: Layers) = store.now.values.sumOf { it.bytes() } + store.before.values.sumOf { it.bytes() }
        val inks = LayerSnapshot(bytes(ink) + userStores.values.sumOf(::bytes), reach(ink, false), reach(ink, true))
        val background = LayerSnapshot(bytes(bg), reach(bg, false), reach(bg, true))
        val highlights = hlCaches.values.sumOf { it.surface.width.toLong() * it.surface.height * 4L }
        return CacheSnapshot(inks, background, inks.bytes + background.bytes + highlights, cacheBudget())
    }

    private fun reach(store: Layers, down: Boolean): Double {
        if (pageRects.size != document.pages.size || viewportH <= 0) return 0.0
        val view = visibleContentRect()
        val edge = if (down) view.bottom else view.top
        var end = edge
        val rows = if (verticalScroll) rowRanges() else listOf(drawablePageRange())
        for (row in if (down) rows else rows.asReversed()) {
            var gap: Double? = null
            var far: Double? = null
            for (i in row) {
                val pr = pageRects[i]
                if (if (down) pr.bottom <= edge else pr.top >= edge) continue
                far = if (down) max(far ?: pr.bottom, pr.bottom) else min(far ?: pr.top, pr.top)
                val g = gapPast(store, i, edge, down) ?: continue
                gap = if (gap == null) g else if (down) min(gap, g) else max(gap, g)
            }
            end = gap ?: far ?: continue
            if (gap != null) break
        }
        return abs(end - edge) * zoom / viewportH
    }

    private fun gapPast(store: Layers, i: Int, edge: Double, down: Boolean): Double? {
        val page = document.pages[i]
        if (store === bg && !hasPageBackground(page)) return null
        val pr = pageRects[i]
        if (store === ink && page.layers.entries.size > 1) {
            if (isPastResolutionCap()) return null
            val order = orders[page] ?: return if (down) max(pr.top, edge) else min(pr.bottom, edge)
            val gaps = order.layers.values.flatMap { layer ->
                layer.parts.mapNotNull { part ->
                    val partStore = userStores[part] ?: return if (down) max(pr.top, edge) else min(pr.bottom, edge)
                    gapPast(partStore, i, edge, down)
                }
            }
            return if (down) gaps.minOrNull() else gaps.maxOrNull()
        }
        val layer = store.now[page]?.takeIf { it.fits(page) } ?: return if (down) max(pr.top, edge) else min(pr.bottom, edge)
        var gap: Double? = null
        for (k in layer.bands.indices) {
            if (layer.bands[k] != null) continue
            val at = fromPageSpaceRect(i, layer.grid.onPage(k))
            if (if (down) at.bottom <= edge else at.top >= edge) continue
            val from = if (down) max(at.top, edge) else min(at.bottom, edge)
            gap = if (gap == null) from else if (down) min(gap, from) else max(gap, from)
        }
        return gap
    }

    var lastOpenReadMs = -1L
    var lastOpenTotalMs = -1L

    var lastOpenInflateMs = -1L
    var lastOpenParseMs = -1L
    var lastOpenAssetsMs = -1L
    var lastOpenCompactMs = -1L

    var lastOpenCompacted = false

    var openFileBytes = -1L
    var lastSaveBytes = -1L

    var lastSaveTotalMs = -1L
    var lastSaveSnapshotMs = -1L
    var lastSaveEncodeMs = -1L
    var lastSaveCopyMs = -1L

    var lastSaveManifestMs = -1L
    var lastSaveAssetsMs = -1L

    var lastSaveDeflateMs = -1L
    var lastSaveManifestBytes = -1L

    var autosaveStatus = "idle"

    companion object {
        const val MARGIN = 48.0

        private const val EDGE_MOVE_MS = 1000L
        private const val EDGE_MOVE_SLOP = 3.0
        const val MIN_ZOOM = 0.12
        const val MAX_ZOOM = 16.0
        const val ZOOM_STEP = 1.25

        const val SNAP_TO_FIT_WIDTH = 0.05
        const val CTRL_WHEEL_BASE = 1.01

        const val INK_BAND_PX = 512

        const val BG_BAND_PX = 2048

        const val INK_GUTTER_PX = 1

        const val FILL_SHARE = 0.75

        const val BG_GUTTER_PX = 32

        const val HL_PAD = 2.0

        const val SHARP_EDIT_PAD = 2.0

        const val TOP_GAP = 16.0
        val TRANSPARENT = Rgba(0, 0, 0, 0)
    }
}
