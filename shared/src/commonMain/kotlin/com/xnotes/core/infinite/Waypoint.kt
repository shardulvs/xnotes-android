package com.xnotes.core.infinite

data class Waypoint(
    val name: String,
    val cx: Double,
    val cy: Double,
    val zoom: Double,
) {
    companion object {
        const val MAX_NAME_LENGTH = 48

        fun sanitizeName(raw: String): String = raw.trim().take(MAX_NAME_LENGTH)
    }
}
