package com.xnotes.core.model

import kotlin.concurrent.Volatile

data class AudioLook(
    val body: Rgba,
    val disc: Rgba,
    val glyph: Rgba,
    val name: Rgba,
    val time: Rgba,
    val timeActive: Rgba,
    val bar: Rgba,
    val barPlayed: Rgba,
    val barPending: Rgba,
) {
    companion object {
        fun of(primary: Rgba, onPrimary: Rgba, primaryContainer: Rgba, onPrimaryContainer: Rgba, paper: Rgba): AudioLook {
            val body = mix(primaryContainer, paper, 0.5)
            return AudioLook(
                body = body,
                disc = primary,
                glyph = onPrimary,
                name = onPrimaryContainer,
                time = mix(onPrimaryContainer, body, 0.25),
                timeActive = primary,
                bar = mix(primary, body, 0.6),
                barPlayed = primary,
                barPending = mix(primary, body, 0.8),
            )
        }

        val DEFAULT = of(
            primary = Rgba(236, 192, 108),
            onPrimary = Rgba(65, 45, 0),
            primaryContainer = Rgba(93, 66, 1),
            onPrimaryContainer = Rgba(255, 222, 166),
            paper = Rgba(26, 27, 33),
        )

        @Volatile
        var current: AudioLook = DEFAULT

        private fun mix(a: Rgba, b: Rgba, t: Double): Rgba = Rgba(
            (a.r + (b.r - a.r) * t).toInt().coerceIn(0, 255),
            (a.g + (b.g - a.g) * t).toInt().coerceIn(0, 255),
            (a.b + (b.b - a.b) * t).toInt().coerceIn(0, 255),
        )
    }
}
