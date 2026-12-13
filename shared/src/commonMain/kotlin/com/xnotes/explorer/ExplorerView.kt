package com.xnotes.explorer

enum class ExplorerSortKey(val id: String) {
    NAME("name"),
    MODIFIED("modified"),
    CREATED("created"),
    SIZE("size");

    companion object {
        fun fromId(id: String): ExplorerSortKey = entries.firstOrNull { it.id == id } ?: MODIFIED
    }
}

enum class ExplorerLayout(val id: String) {
    GRID("grid"),
    GALLERY("gallery"),
    LIST("list"),
    COLUMNS("columns"),
    TIMELINE("timeline");

    companion object {
        fun fromId(id: String?): ExplorerLayout? = entries.firstOrNull { it.id == id }
    }
}

enum class TileSize(val id: String) {
    S("s"),
    M("m"),
    L("l"),
    XL("xl");

    companion object {
        fun fromId(id: String?): TileSize = entries.firstOrNull { it.id == id } ?: M
    }
}

enum class ThumbShape(val id: String) {
    TOP("top"),
    PAGE("page");

    companion object {
        fun fromId(id: String?): ThumbShape = entries.firstOrNull { it.id == id } ?: TOP
    }
}

enum class GroupBy(val id: String) {
    NONE("none"),
    DATE("date"),
    KIND("kind"),
    COLOUR("colour");

    companion object {
        fun fromId(id: String?): GroupBy = entries.firstOrNull { it.id == id } ?: DATE
    }
}

enum class FolderPlacement(val id: String) {
    TOP("top"),
    MIXED("mixed"),
    HIDDEN("hidden");

    companion object {
        fun fromId(id: String?): FolderPlacement = entries.firstOrNull { it.id == id } ?: TOP
    }
}

data class ExplorerView(
    val layout: ExplorerLayout = ExplorerLayout.GRID,
    val tileSize: TileSize = TileSize.M,
    val thumb: ThumbShape = ThumbShape.TOP,
    val showKind: Boolean = true,
    val showPages: Boolean = true,
    val showTime: Boolean = true,
    val showSize: Boolean = false,
    val showColour: Boolean = true,
    val groupBy: GroupBy = GroupBy.DATE,
    val sortKey: ExplorerSortKey = ExplorerSortKey.MODIFIED,
    val descending: Boolean = true,
    val folders: FolderPlacement = FolderPlacement.TOP,
    val compactRows: Boolean = false,
    val timelineByCreated: Boolean = true,
) {
    companion object
}
