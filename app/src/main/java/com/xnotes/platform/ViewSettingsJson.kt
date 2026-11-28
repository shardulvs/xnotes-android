package com.xnotes.platform

import com.xnotes.canvas.PdfColorFilter
import com.xnotes.canvas.ReaderPageMode
import com.xnotes.canvas.ReaderSettings
import com.xnotes.canvas.ViewOverrides
import com.xnotes.canvas.ViewSettings
import com.xnotes.canvas.ViewingMode
import com.xnotes.core.model.Rgba
import org.json.JSONObject

/**
 * JSON (de)serialization for the global [ViewSettings] defaults (the View menu's Global
 * tab, stored in settings.json). Fields equal to [base] are omitted on write and every field is
 * forgiving on read, an absent one taking [base]'s value, so older files load with the default.
 */
internal object ViewSettingsJson {

    fun write(o: JSONObject, s: ViewSettings, base: ViewSettings = ViewSettings()): JSONObject = o.apply {
        if (s.mode != base.mode) put("mode", s.mode.id)
        if (s.verticalScroll != base.verticalScroll) put("verticalScroll", s.verticalScroll)
        if (s.horizontal != base.horizontal) put("horizontal", s.horizontal)
        if (s.freeMovement != base.freeMovement) put("freeMovement", s.freeMovement)
        if (s.contrast != base.contrast) put("contrast", s.contrast)
        if (s.invert != base.invert) put("invert", s.invert)
        if (s.brightness != base.brightness) put("brightness", s.brightness)
        if (s.sepia != base.sepia) put("sepia", s.sepia)
        if (s.multiply != base.multiply) put("multiply", Rgba.toHex(s.multiply))
        if (s.screen != base.screen) put("screen", Rgba.toHex(s.screen))
        if (s.keepImages != base.keepImages) put("keepImages", s.keepImages)
        if (s.rotation != base.rotation) put("rotation", s.rotation)
        if (s.scrollbar != base.scrollbar) put("scrollbar", s.scrollbar)
        if (s.pageGap != base.pageGap) put("pageGap", s.pageGap)
        if (s.turnAnimation != base.turnAnimation) put("turnAnimation", s.turnAnimation)
        if (s.pageCurl != base.pageCurl) put("pageCurl", s.pageCurl)
    }

    fun read(o: JSONObject, base: ViewSettings = ViewSettings()): ViewSettings = ViewSettings(
        mode = ViewingMode.fromId(o.optString("mode", base.mode.id)),
        verticalScroll = o.optBoolean("verticalScroll", base.verticalScroll),
        horizontal = o.optBoolean("horizontal", base.horizontal),
        freeMovement = o.optBoolean("freeMovement", base.freeMovement),
        contrast = o.optInt("contrast", base.contrast).coerceIn(0, 200),
        invert = o.optInt("invert", base.invert).coerceIn(0, 100),
        brightness = o.optInt("brightness", base.brightness).coerceIn(0, 200),
        sepia = o.optInt("sepia", base.sepia).coerceIn(0, 200),
        multiply = blendColor(o, "multiply") ?: base.multiply,
        screen = blendColor(o, "screen") ?: base.screen,
        keepImages = o.optBoolean("keepImages", base.keepImages),
        rotation = ViewSettings.normalizeRotation(o.optInt("rotation", base.rotation)),
        scrollbar = o.optBoolean("scrollbar", base.scrollbar),
        pageGap = o.optInt("pageGap", base.pageGap).coerceIn(0, ViewSettings.PAGE_GAP_MAX),
        turnAnimation = o.optBoolean("turnAnimation", base.turnAnimation),
        pageCurl = o.optBoolean("pageCurl", base.pageCurl),
    )
}

/** JSON for [ReaderSettings]: its view fields as [ViewSettingsJson] writes them, with the reader's own beside them. */
internal object ReaderSettingsJson {

    // The reader keeps its own turnAnimation under the same key, so its view's never goes in or comes out.
    fun write(s: ReaderSettings): JSONObject = ViewSettingsJson.write(JSONObject(), s.view.copy(turnAnimation = ViewSettings().turnAnimation)).apply {
        put("pageMode", s.pageMode.id)
        put("turnAnimation", s.turnAnimation)
        put("tapToTurn", s.tapToTurn)
    }

    fun read(o: JSONObject): ReaderSettings = ReaderSettings(
        view = ViewSettingsJson.read(o).copy(turnAnimation = ViewSettings().turnAnimation),
        pageMode = ReaderPageMode.fromId(o.optString("pageMode")),
        turnAnimation = o.optBoolean("turnAnimation", true),
        tapToTurn = o.optBoolean("tapToTurn", true),
    )
}

/** A blend-filter colour as `#rrggbb`; null when absent or malformed. Always opaque: alpha is
 *  meaningless for a blend and would otherwise break the identity ("off") comparison. */
private fun blendColor(o: JSONObject, key: String): Rgba? =
    Rgba.fromHex(o.optString(key))?.withAlpha(255)

/**
 * JSON (de)serialization for per-note [ViewOverrides], shared by the per-note view store
 * and the session sidecar. Null (inherit-the-default) fields are omitted on write and an
 * absent key reads back as null, so entries written before a field existed keep
 * inheriting it — including entries from the era when these values were per-note only,
 * whose explicitly-written fields load as overrides.
 */
internal object ViewOverridesJson {

    fun write(o: JSONObject, s: ViewOverrides): JSONObject = o.apply {
        s.mode?.let { put("mode", it.id) }
        s.verticalScroll?.let { put("verticalScroll", it) }
        s.horizontal?.let { put("horizontal", it) }
        s.freeMovement?.let { put("freeMovement", it) }
        s.contrast?.let { put("contrast", it) }
        s.invert?.let { put("invert", it) }
        s.brightness?.let { put("brightness", it) }
        s.sepia?.let { put("sepia", it) }
        s.multiply?.let { put("multiply", Rgba.toHex(it)) }
        s.screen?.let { put("screen", Rgba.toHex(it)) }
        s.keepImages?.let { put("keepImages", it) }
        s.rotation?.let { put("rotation", it) }
        s.scrollbar?.let { put("scrollbar", it) }
        s.pageGap?.let { put("pageGap", it) }
        s.turnAnimation?.let { put("turnAnimation", it) }
        s.pageCurl?.let { put("pageCurl", it) }
    }

    fun read(o: JSONObject): ViewOverrides = ViewOverrides(
        mode = if (o.has("mode")) ViewingMode.fromId(o.optString("mode")) else null,
        verticalScroll = if (o.has("verticalScroll")) o.optBoolean("verticalScroll", true) else null,
        horizontal = if (o.has("horizontal")) o.optBoolean("horizontal", false) else null,
        freeMovement = if (o.has("freeMovement")) o.optBoolean("freeMovement", false) else null,
        contrast = if (o.has("contrast")) o.optInt("contrast", 100).coerceIn(0, 200) else null,
        invert = if (o.has("invert")) o.optInt("invert", 0).coerceIn(0, 100) else null,
        brightness = if (o.has("brightness")) o.optInt("brightness", 100).coerceIn(0, 200) else null,
        sepia = if (o.has("sepia")) o.optInt("sepia", 0).coerceIn(0, 200) else null,
        multiply = blendColor(o, "multiply"),
        screen = blendColor(o, "screen"),
        keepImages = if (o.has("keepImages")) o.optBoolean("keepImages", false) else null,
        rotation = if (o.has("rotation")) ViewSettings.normalizeRotation(o.optInt("rotation", 0)) else null,
        scrollbar = if (o.has("scrollbar")) o.optBoolean("scrollbar", false) else null,
        pageGap = if (o.has("pageGap")) o.optInt("pageGap", 16).coerceIn(0, ViewSettings.PAGE_GAP_MAX) else null,
        turnAnimation = if (o.has("turnAnimation")) o.optBoolean("turnAnimation", true) else null,
        pageCurl = if (o.has("pageCurl")) o.optBoolean("pageCurl", false) else null,
    )
}
