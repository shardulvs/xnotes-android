package com.xnotes.core.tools

enum class Tool(val id: String) {
    PEN("pen"),
    DASHED("dashed"),
    CALLIGRAPHY("calligraphy"),
    SPEED("speed"),
    TAPER("taper"),
    HIGHLIGHTER("highlighter"),
    ERASER("eraser"),
    PAN("pan"),
    SELECT("select"),
    LASSO("lasso"),
    SCREENSHOT("screenshot"),
    SHAPE("shape"),
    TEXT("text"),
    TEXT_BOX("text_box"),
    IMAGE("image"),

    MARKUP("markup"),

    TAPE("tape"),

    INSERT_SPACE("insert_space"),

    MAP("map");

    val isStroke: Boolean get() = this == PEN || this == DASHED || this == CALLIGRAPHY ||
        this == SPEED || this == TAPER || this == HIGHLIGHTER

    val isPen: Boolean get() = isStroke && this != HIGHLIGHTER

    val fingerPansWhenOff: Boolean get() = isStroke ||
        this == SELECT || this == LASSO || this == SCREENSHOT || this == SHAPE || this == ERASER || this == MARKUP || this == TAPE ||
        this == INSERT_SPACE

    companion object {
        fun fromId(id: String?): Tool? = entries.firstOrNull { it.id == id }

        val DEFAULT = PAN

        val pens: List<Tool> = entries.filter { it.isPen }

        val wheelOrder = listOf(PEN, DASHED, CALLIGRAPHY, SPEED, TAPER, HIGHLIGHTER, ERASER, SELECT, LASSO, INSERT_SPACE, SCREENSHOT, TAPE, SHAPE, TEXT, MARKUP, PAN)
    }
}
