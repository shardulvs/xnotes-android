package com.xnotes.canvas

import com.xnotes.core.model.Rgba

enum class ViewingMode(val id: String) {
    SINGLE("single"),

    DOUBLE("double"),

    COVER("cover");

    companion object {
        fun fromId(id: String?): ViewingMode = entries.firstOrNull { it.id == id } ?: SINGLE
    }
}

data class ViewSettings(
    val mode: ViewingMode = ViewingMode.SINGLE,
    val verticalScroll: Boolean = true,
    val freeMovement: Boolean = false,
    val contrast: Int = 100, // 0..200, 100 = untouched
    val invert: Int = 0, // 0..100
    val brightness: Int = 100, // 0..200, 100 = untouched
    val sepia: Int = 0, // 0..200, 0 = untouched (CSS stops at 100, past it the tint keeps going)
    val multiply: Rgba = PdfColorFilter.MULTIPLY_OFF,
    val screen: Rgba = PdfColorFilter.SCREEN_OFF,
    val keepImages: Boolean = false,
    val rotation: Int = 0,
    val scrollbar: Boolean = false,
) {
    val filtersOn: Boolean
        get() = contrast != 100 || invert != 0 || brightness != 100 || sepia != 0 ||
            multiply != PdfColorFilter.MULTIPLY_OFF || screen != PdfColorFilter.SCREEN_OFF

    fun withLayoutOf(o: ViewSettings): ViewSettings = copy(
        mode = o.mode,
        verticalScroll = o.verticalScroll,
        freeMovement = o.freeMovement,
        rotation = o.rotation,
        scrollbar = o.scrollbar,
    )

    companion object {
        val ROTATIONS = listOf(0, 90, 180, 270)

        @Suppress("UNUSED_PARAMETER")
        fun factory(dark: Boolean): ViewSettings = ViewSettings(keepImages = true)

        fun normalizeRotation(deg: Int): Int = (((deg % 360) + 360) % 360) / 90 * 90
    }
}

data class ViewOverrides(
    val mode: ViewingMode? = null,
    val verticalScroll: Boolean? = null,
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
) {
    fun resolve(defaults: ViewSettings): ViewSettings = ViewSettings(
        mode = mode ?: defaults.mode,
        verticalScroll = verticalScroll ?: defaults.verticalScroll,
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
    )
}
