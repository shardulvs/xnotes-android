package com.xnotes.canvas

import com.xnotes.core.model.Rgba

/** How pages are grouped into rows on the canvas (the View menu's viewing mode). */
enum class ViewingMode(val id: String) {
    /** One page per row (the classic column). */
    SINGLE("single"),

    /** Two pages side by side: 1-2, 3-4, ... */
    DOUBLE("double"),

    /** Page 1 alone (the cover), then pairs: 2-3, 4-5, ... */
    COVER("cover");

    companion object {
        fun fromId(id: String?): ViewingMode = entries.firstOrNull { it.id == id } ?: SINGLE
    }
}

/**
 * A complete set of View-menu settings. Used in two roles: the app-wide **defaults**
 * (saved via the menu's "Default for all notes" checkbox, persisted in
 * [com.xnotes.settings.Settings], one set for light and one for dark and OLED, sharing their
 * layout) and the **resolved** effective settings of the open
 * note ([ViewOverrides.resolve]). The colour filters follow CSS filter semantics and are
 * applied to the PDF page raster only, in the fixed order contrast, invert, brightness, sepia,
 * multiply, screen.
 */
data class ViewSettings(
    val mode: ViewingMode = ViewingMode.SINGLE,
    /** True = continuous vertical scroll; false = paginated horizontal page-flip. */
    val verticalScroll: Boolean = true,
    /** With [verticalScroll], the pages run left to right in one strip instead of top down. */
    val horizontal: Boolean = false,
    /** Pinches never snap to a fit. Vertical scroll: any page edge can reach the viewport centre. Paginated: pages move up and down freely. */
    val freeMovement: Boolean = false,
    val contrast: Int = 100, // 0..200, 100 = untouched
    val invert: Int = 0, // 0..100
    val brightness: Int = 100, // 0..200, 100 = untouched
    val sepia: Int = 0, // 0..200, 0 = untouched (CSS stops at 100, past it the tint keeps going)
    /** MULTIPLY blend colour, like laying a highlighter over the page: white = untouched. */
    val multiply: Rgba = PdfColorFilter.MULTIPLY_OFF,
    /** SCREEN blend colour, the inverse highlighter (lifts the blacks): black = untouched. */
    val screen: Rgba = PdfColorFilter.SCREEN_OFF,
    /** Embedded PDF images keep their original pixels instead of taking the filters. */
    val keepImages: Boolean = false,
    /** Whole-file page rotation, clockwise degrees: 0, 90, 180 or 270. */
    val rotation: Int = 0,
    /** Whether the canvas-area scrollbar is shown (off by default). */
    val scrollbar: Boolean = false,
    /** Space in content px around the pages: beside them, between them and above and below. */
    val pageGap: Int = 16,
    /** Paginated turns animate; off, a turn lands at once, the e-ink way. */
    val turnAnimation: Boolean = true,
    /** Paginated turns roll the page over like paper instead of sliding it. */
    val pageCurl: Boolean = false,
) {
    /** Whether any colour filter changes the PDF page. */
    val filtersOn: Boolean
        get() = contrast != 100 || invert != 0 || brightness != 100 || sepia != 0 ||
            multiply != PdfColorFilter.MULTIPLY_OFF || screen != PdfColorFilter.SCREEN_OFF

    /** These filters with [o]'s layout, the half both themes share. */
    fun withLayoutOf(o: ViewSettings): ViewSettings = copy(
        mode = o.mode,
        verticalScroll = o.verticalScroll,
        horizontal = o.horizontal,
        freeMovement = o.freeMovement,
        rotation = o.rotation,
        scrollbar = o.scrollbar,
        pageGap = o.pageGap,
        turnAnimation = o.turnAnimation,
        pageCurl = o.pageCurl,
    )

    companion object {
        val ROTATIONS = listOf(0, 90, 180, 270)
        const val PAGE_GAP_MAX = 64

        /** The defaults until the user saves their own: dark and OLED invert PDF pages, and images keep their colours. */
        fun factory(dark: Boolean): ViewSettings = ViewSettings(invert = if (dark) 95 else 0, keepImages = true)

        /** Snap any degree value onto the supported quarter turns. */
        fun normalizeRotation(deg: Int): Int = (((deg % 360) + 360) % 360) / 90 * 90
    }
}

/** How reader mode moves between pages. */
enum class ReaderPageMode(val id: String) {
    VERTICAL("vertical"),
    HORIZONTAL("horizontal"),

    /** One page at a time, turned by a swipe, a tap at the side or a key, like an e-ink reader. */
    SINGLE("single");

    companion object {
        fun fromId(id: String?): ReaderPageMode = entries.firstOrNull { it.id == id } ?: VERTICAL
    }
}

/** Reader mode's own display settings, kept apart from the View settings notes are edited with. */
data class ReaderSettings(
    /** Its [ViewSettings.verticalScroll] is ignored: [pageMode] decides. */
    val view: ViewSettings = ViewSettings(),
    val pageMode: ReaderPageMode = ReaderPageMode.VERTICAL,
    val turnAnimation: Boolean = true,
    val tapToTurn: Boolean = true,
) {
    /** The settings the canvas runs on while reading. */
    val resolved: ViewSettings get() = view.copy(
            verticalScroll = pageMode != ReaderPageMode.SINGLE,
            horizontal = pageMode == ReaderPageMode.HORIZONTAL,
            turnAnimation = turnAnimation,
        )
}

/**
 * Per-note View-menu overrides: null fields inherit the global [ViewSettings]
 * defaults, set fields shadow them for this note. Scoped to the
 * open file but stored app-side — in [com.xnotes.platform.ViewStateStore] for folder
 * notes and the session sidecar for the open note, exactly like zoom and scroll —
 * never in the .xnote format.
 */
data class ViewOverrides(
    val mode: ViewingMode? = null,
    val verticalScroll: Boolean? = null,
    val horizontal: Boolean? = null,
    val freeMovement: Boolean? = null,
    val contrast: Int? = null,
    val invert: Int? = null,
    val brightness: Int? = null,
    val sepia: Int? = null,
    val multiply: Rgba? = null,
    val screen: Rgba? = null,
    val keepImages: Boolean? = null,
    val rotation: Int? = null,
    val scrollbar: Boolean? = null,
    val pageGap: Int? = null,
    val turnAnimation: Boolean? = null,
    val pageCurl: Boolean? = null,
) {
    /** The note's effective settings: every null falls back to [defaults]. */
    fun resolve(defaults: ViewSettings): ViewSettings = ViewSettings(
        mode = mode ?: defaults.mode,
        verticalScroll = verticalScroll ?: defaults.verticalScroll,
        horizontal = horizontal ?: defaults.horizontal,
        freeMovement = freeMovement ?: defaults.freeMovement,
        contrast = contrast ?: defaults.contrast,
        invert = invert ?: defaults.invert,
        brightness = brightness ?: defaults.brightness,
        sepia = sepia ?: defaults.sepia,
        multiply = multiply ?: defaults.multiply,
        screen = screen ?: defaults.screen,
        keepImages = keepImages ?: defaults.keepImages,
        rotation = rotation ?: defaults.rotation,
        scrollbar = scrollbar ?: defaults.scrollbar,
        pageGap = pageGap ?: defaults.pageGap,
        turnAnimation = turnAnimation ?: defaults.turnAnimation,
        pageCurl = pageCurl ?: defaults.pageCurl,
    )
}
