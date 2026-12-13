package com.xnotes.settings

data class ToolbarLook(
    val position: ToolbarPosition = ToolbarPosition.TOP,
    val size: ToolbarSize = ToolbarSize.REGULAR,
    val floating: Boolean = false,
)

enum class ToolbarPosition(val id: String) {
    TOP("top"),
    BOTTOM("bottom"),
    LEFT("left"),
    RIGHT("right");

    val vertical: Boolean get() = this == LEFT || this == RIGHT

    companion object {
        fun fromId(id: String): ToolbarPosition = entries.find { it.id == id } ?: TOP
    }
}

enum class ToolbarSize(val id: String) {
    COMPACT("compact"),
    REGULAR("regular"),
    COMFORTABLE("comfortable");

    companion object {
        fun fromId(id: String): ToolbarSize = entries.find { it.id == id } ?: REGULAR
    }
}

data class ToolbarLanding(val position: ToolbarPosition, val floating: Boolean)

fun toolbarLanding(x: Float, y: Float, w: Float, h: Float, from: ToolbarLanding, pull: Float, push: Float, other: Float): ToolbarLanding {
    val reach = listOf(ToolbarPosition.TOP to y, ToolbarPosition.BOTTOM to h - y, ToolbarPosition.LEFT to x, ToolbarPosition.RIGHT to w - x)
    val (edge, depth) = reach.minBy { it.second }
    val band = when {
        edge != from.position -> other
        from.floating -> push
        else -> pull
    }
    return ToolbarLanding(edge, floating = depth > band)
}
