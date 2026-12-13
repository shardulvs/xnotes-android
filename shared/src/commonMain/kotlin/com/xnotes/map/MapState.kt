package com.xnotes.map

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.Stroke

@kotlin.jvm.JvmInline
value class NodeId(val value: String) {
    override fun toString() = value
}

@kotlin.jvm.JvmInline
value class RelationId(val value: String) {
    override fun toString() = value
}

data class Vec(val dx: Double, val dy: Double) {
    operator fun plus(o: Vec) = Vec(dx + o.dx, dy + o.dy)
    val isZero: Boolean get() = dx == 0.0 && dy == 0.0

    companion object {
        val ZERO = Vec(0.0, 0.0)
    }
}

data class Size(val w: Double, val h: Double) {
    companion object {
        val ZERO = Size(0.0, 0.0)
    }
}

enum class LayoutKind(val id: String) {
    RIGHT("right"),

    BALANCED("balanced"),

    ORG("org"),

    INDENT("indent");

    companion object {
        fun fromId(id: String?): LayoutKind? = entries.firstOrNull { it.id == id }
    }
}

enum class NodeShape(val id: String) {
    ROUNDED("rounded"),
    ELLIPSE("ellipse"),

    UNDERLINE("underline");

    companion object {
        fun fromId(id: String?): NodeShape? = entries.firstOrNull { it.id == id }
    }
}

data class NodeStyle(
    val shape: NodeShape = NodeShape.ROUNDED,
    val border: Rgba = Rgba(0, 0, 0),
    val fill: Rgba? = Rgba(255, 255, 255),
    val text: Rgba = Rgba(0, 0, 0),
    val borderWidth: Double = 2.0,
    val textSize: Double = 27.0,
    val bold: Boolean = false,
) {
    companion object {
        val ROOT = NodeStyle(borderWidth = 3.0, textSize = 34.0, bold = true)

        val TOPIC = NodeStyle()
    }
}

data class NodeInk(val width: Double, val height: Double, val strokes: List<Stroke>) {
    val isEmpty: Boolean get() = strokes.isEmpty() && width == 0.0 && height == 0.0

    override fun equals(other: Any?): Boolean =
        other is NodeInk && other.width == width && other.height == height &&
            other.strokes.size == strokes.size && other.strokes.indices.all { other.strokes[it] === strokes[it] }

    override fun hashCode(): Int = (width.hashCode() * 31 + height.hashCode()) * 31 + strokes.size

    companion object {
        val NONE = NodeInk(0.0, 0.0, emptyList())
    }
}

enum class SourceKind(val id: String) {
    NOTE_PAGE("note_page"),

    PDF_PAGE("pdf_page"),

    CANVAS("canvas");

    companion object {
        fun fromId(id: String?): SourceKind? = entries.firstOrNull { it.id == id }
    }
}

data class SourceRef(
    val id: String,
    val kind: SourceKind,
    val documentId: String,
    val pageId: String?,
    val label: String,
)

data class MapNode(
    val id: NodeId,
    val title: String = "",
    val style: NodeStyle = NodeStyle.TOPIC,
    val ink: NodeInk = NodeInk.NONE,
    val sources: List<SourceRef> = emptyList(),
    val width: Double? = null,
)

enum class RelationArrow(val id: String) {
    NONE("none"),
    FORWARD("forward"),
    BACKWARD("backward"),
    BOTH("both");

    companion object {
        fun fromId(id: String?): RelationArrow? = entries.firstOrNull { it.id == id }
    }
}

data class Relation(
    val id: RelationId,
    val from: NodeId,
    val to: NodeId,
    val label: String = "",
    val arrow: RelationArrow = RelationArrow.NONE,
    val color: Rgba = Rgba(0, 0, 0),
)

data class MapState(
    val nodes: Map<NodeId, MapNode> = emptyMap(),
    val roots: List<NodeId> = emptyList(),
    val parent: Map<NodeId, NodeId> = emptyMap(),
    val children: Map<NodeId, List<NodeId>> = emptyMap(),
    val rootOrigin: Map<NodeId, Pt> = emptyMap(),
    val layout: Map<NodeId, LayoutKind> = emptyMap(),
    val offsets: Map<NodeId, Vec> = emptyMap(),
    val layers: Map<NodeId, String> = emptyMap(),
    val relations: Map<RelationId, Relation> = emptyMap(),
) {
    fun childrenOf(id: NodeId): List<NodeId> = children[id].orEmpty()

    fun rootOf(id: NodeId): NodeId {
        var cur = id
        while (true) cur = parent[cur] ?: return cur
    }

    val isEmpty: Boolean get() = nodes.isEmpty()

    companion object {
        val EMPTY = MapState()
    }
}

data class NodePlacement(
    val id: NodeId,
    val rect: Rect,
    val side: GrowSide,
    val depth: Int,
)

enum class GrowSide { RIGHT, LEFT, DOWN, INDENT }

data class TreeEdge(val parent: NodeId, val child: NodeId, val from: Pt, val to: Pt, val side: GrowSide)
