package com.xnotes.platform

import com.xnotes.canvas.ViewOverrides
import com.xnotes.canvas.ViewSettings
import com.xnotes.canvas.ViewingMode
import com.xnotes.core.model.Rgba
import org.json.JSONObject

internal object ViewSettingsJson {

    fun write(o: JSONObject, s: ViewSettings, base: ViewSettings = ViewSettings()): JSONObject = o.apply {
        if (s.mode != base.mode) put("mode", s.mode.id)
        if (s.verticalScroll != base.verticalScroll) put("verticalScroll", s.verticalScroll)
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
    }

    fun read(o: JSONObject, base: ViewSettings = ViewSettings()): ViewSettings = ViewSettings(
        mode = ViewingMode.fromId(o.optString("mode", base.mode.id)),
        verticalScroll = o.optBoolean("verticalScroll", base.verticalScroll),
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
    )
}

private fun blendColor(o: JSONObject, key: String): Rgba? =
    Rgba.fromHex(o.optString(key))?.withAlpha(255)

internal object ViewOverridesJson {

    fun write(o: JSONObject, s: ViewOverrides): JSONObject = o.apply {
        s.mode?.let { put("mode", it.id) }
        s.verticalScroll?.let { put("verticalScroll", it) }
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
    }

    fun read(o: JSONObject): ViewOverrides = ViewOverrides(
        mode = if (o.has("mode")) ViewingMode.fromId(o.optString("mode")) else null,
        verticalScroll = if (o.has("verticalScroll")) o.optBoolean("verticalScroll", true) else null,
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
    )
}
