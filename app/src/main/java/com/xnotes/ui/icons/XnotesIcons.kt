package com.xnotes.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * The line-icon set (spec 11 §3), built as Compose [ImageVector]s straight from
 * the reference SVG path bodies (Feather/Lucide). Each is a 24x24 viewBox, 2px
 * round-capped stroke, no fill; the stroke colour is a placeholder recoloured by
 * the `Icon` tint at use. The fit glyphs alone are 28 wide ([wide]).
 *
 * [icon] joins its path strings into one path before parsing, so every string after
 * the first must open with an ABSOLUTE moveto. A relative "m" there starts from the
 * previous subpath's current point, not the origin, and the stroke lands off-canvas.
 */
object XnotesIcons {

    private fun icon(vararg pathData: String): ImageVector = build(24f, pathData)

    /** An [icon] filled in as well as outlined, for a mark that is on. */
    private fun solid(vararg pathData: String): ImageVector = build(24f, pathData, filled = true)

    /** Only the inside of an [icon], to lie under its outline in a colour of its own. */
    private fun inside(vararg pathData: String): ImageVector = build(24f, pathData, filled = true, outlined = false)

    /** An icon 28 across: room for an arrow between two walls at the set's stroke. */
    private fun wide(vararg pathData: String): ImageVector = build(28f, pathData)

    private fun build(width: Float, pathData: Array<out String>, filled: Boolean = false, outlined: Boolean = true): ImageVector {
        val nodes = PathParser().parsePathString(pathData.joinToString(" ")).toNodes()
        return ImageVector.Builder(
            name = "xn",
            defaultWidth = width.dp,
            defaultHeight = 24.dp,
            viewportWidth = width,
            viewportHeight = 24f,
        ).addPath(
            pathData = nodes,
            fill = if (filled) SolidColor(Color.White) else null,
            stroke = if (outlined) SolidColor(Color.White) else null,
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
    }

    private fun circle(cx: Double, cy: Double, r: Double): String =
        "M ${cx - r} $cy a $r $r 0 1 0 ${2 * r} 0 a $r $r 0 1 0 ${-2 * r} 0"

    private fun rect(x: Double, y: Double, w: Double, h: Double): String =
        "M $x $y h $w v $h h ${-w} Z"

    private fun roundRect(x: Double, y: Double, w: Double, h: Double, r: Double): String =
        "M ${x + r} $y h ${w - 2 * r} a $r $r 0 0 1 $r $r v ${h - 2 * r} " +
            "a $r $r 0 0 1 ${-r} $r h ${-(w - 2 * r)} a $r $r 0 0 1 ${-r} ${-r} " +
            "v ${-(h - 2 * r)} a $r $r 0 0 1 $r ${-r} Z"

    private fun ellipse(cx: Double, cy: Double, rx: Double, ry: Double): String =
        "M ${cx - rx} $cy a $rx $ry 0 1 0 ${2 * rx} 0 a $rx $ry 0 1 0 ${-2 * rx} 0"

    // Pen, calligraphy, speed, taper and highlighter use the designed vector drawables
    // in res/drawable/ic_stroke_* (referenced from the toolbar), not built-in line glyphs.
    // The block and the paper it rests on, without Lucide's crease across the body. The crease
    // spent its life off-canvas behind the relative-moveto bug, and the plain block turned out
    // to read better at 22dp, so it stays gone on purpose.
    val eraser = icon(
        "m7 21-4.3-4.3a1.7 1.7 0 0 1 0-2.4l9.6-9.6a1.7 1.7 0 0 1 2.4 0l5.6 5.6a1.7 1.7 0 0 1 0 2.4L13 21Z",
        "M22 21H7",
    )
    val eyedropper = icon(
        "m2 22 1-1h3l9-9",
        "M3 21v-3l9-9",
        "M15 6l3.4-3.4a2.1 2.1 0 1 1 3 3L18 9l.4.4a2.1 2.1 0 1 1-3 3l-3.8-3.8a2.1 2.1 0 1 1 3-3l.4.4Z",
    )
    val pan = icon("M5 9 2 12l3 3", "M9 5l3-3 3 3", "M15 19l-3 3-3-3", "M19 9l3 3-3 3", "M2 12h20", "M12 2v20")
    val select = icon("M3 3l7.07 16.97 2.51-7.39 7.39-2.51Z", "M13 13l6 6")
    // Free selection, drawn as the marquee it leaves behind: a freehand loop in marching ants.
    val lasso = icon(
        "M21.4 8.3Q22.9 10.4 21.7 12.8", "M19.7 14.9Q17.6 16.1 15.5 17.3",
        "M13 18.8Q10.8 19.9 8.4 19.6", "M5.7 18.5Q3.7 16.9 3.6 14.4",
        "M3.6 11.4Q3.7 9 4.9 6.9", "M7.1 4.9Q9.3 3.9 11.7 4.3",
        "M14.6 4.8Q17 5.4 19.1 6.4",
    )
    val shape = icon(
        "M8.3 10a.7.7 0 0 1-.626-1.079L11.4 3a.7.7 0 0 1 1.198-.043L16.3 8.9a.7.7 0 0 1-.572 1.1Z",
        rect(3.0, 14.0, 7.0, 7.0),
        circle(17.5, 17.5, 3.5),
    )
    // The inline text tool: a caret (I-beam, Lucide "text-cursor"), not the old text-box "T".
    val text = icon(
        "M17 21h-1a4 4 0 0 1-4-4V7a4 4 0 0 1 4-4h1",
        "M7 21h1a4 4 0 0 0 4-4v-1",
        "M7 3h1a4 4 0 0 1 4 4v1",
    )
    // The text box tool: a serif "T" held by corner handles, the box as it looks under edit.
    // A full square would be the fourth identical frame in the bar (page, sidebar, split).
    val textBox = icon(
        "M3 8V4.5A1.5 1.5 0 0 1 4.5 3H8", "M16 3h3.5A1.5 1.5 0 0 1 21 4.5V8",
        "M21 16v3.5a1.5 1.5 0 0 1-1.5 1.5H16", "M8 21H4.5A1.5 1.5 0 0 1 3 19.5V16",
        "M7.5 9.5v-2h9v2", "M12 7.5v9", "M9 16.5h6",
    )

    // The text markup tool: three lines of text, the middle one marked.
    val markup = icon("M4 4.5h16", roundRect(2.5, 8.5, 19.0, 7.0, 2.0), "M6.5 12h11", "M4 19.5h10")

    // Its modes: selecting text (Lucide "text-select"), highlighting it (Lucide "highlighter"), and a
    // squiggle under it (the underline's U over a wave); underline and strikethrough are the flow bar's.
    val textSelect = icon(
        "M5 3a2 2 0 0 0-2 2", "M19 3a2 2 0 0 1 2 2", "M21 19a2 2 0 0 1-2 2", "M5 21a2 2 0 0 1-2-2",
        "M9 3h1", "M9 21h1", "M14 3h1", "M14 21h1", "M3 9v1", "M21 9v1", "M3 14v1", "M21 14v1",
        "M7 8h8", "M7 12h10", "M7 16h6",
    )
    val highlight = icon("M9 11l-6 6v3h9l3-3", "M22 12l-4.6 4.6a2 2 0 0 1-2.8 0l-5.2-5.2a2 2 0 0 1 0-2.8L14 4")
    val squiggly = icon("M6 4v6a6 6 0 0 0 12 0V4", "M4 20q2-2.5 4 0t4 0t4 0t4 0")

    // A markup's note (Lucide "message-square") and the link under it (Lucide "link").
    val note = icon("M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z")
    val link = icon(
        "M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71",
        "M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71",
    )

    // The flow format bar's glyphs (Lucide: bold/italic/underline/strikethrough, lists, list-todo,
    // aligns, indents, sigma, table, code-xml), and the table bar's delete (Lucide "grid-2x2-x").
    val bold = icon("M6 12h9a4 4 0 0 1 0 8H7a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1h7a4 4 0 0 1 0 8")
    val italic = icon("M19 4h-9", "M14 20H5", "M15 4 9 20")
    val underline = icon("M6 4v6a6 6 0 0 0 12 0V4", "M4 20h16")
    val strikethrough = icon("M16 4H9a3 3 0 0 0-2.83 4", "M14 12a4 4 0 0 1 0 8H6", "M4 12h16")
    val listBullet = icon("M3 12h.01", "M3 18h.01", "M3 6h.01", "M8 12h13", "M8 18h13", "M8 6h13")
    val listOrdered = icon("M10 12h11", "M10 18h11", "M10 6h11", "M4 10h2", "M4 6h1v4", "M6 18H4c0-1 2-2 2-3s-1-1.5-2-1")
    val checklist = icon("M13 5h8", "M13 12h8", "M13 19h8", "M3 17l2 2 4-4", roundRect(3.0, 4.0, 6.0, 6.0, 1.0))
    val alignLeft = icon("M15 12H3", "M17 18H3", "M21 6H3")
    val alignCenter = icon("M17 12H7", "M19 18H5", "M21 6H3")
    val alignRight = icon("M21 12H9", "M21 18H7", "M21 6H3")
    val alignJustify = icon("M3 12h18", "M3 18h18", "M3 6h18")
    val indentIncrease = icon("M21 12H11", "M21 18H11", "M21 6H11", "M3 8 7 12 3 16")
    val indentDecrease = icon("M21 12H11", "M21 18H11", "M21 6H11", "M7 8 3 12 7 16")
    val sigma = icon(
        "M18 7V5a1 1 0 0 0-1-1H6.5a.5 .5 0 0 0-.4 .8l4.5 6a2 2 0 0 1 0 2.4l-4.5 6a.5 .5 0 0 0 .4 .8H17a1 1 0 0 0 1-1v-2",
    )
    val table = icon("M12 3v18", roundRect(3.0, 3.0, 18.0, 18.0, 2.0), "M3 9h18", "M3 15h18")
    val code = icon("M18 16l4-4-4-4", "M6 8l-4 4 4 4", "M14.5 4l-5 16")
    val deleteTable = icon(
        "M12 3v17a1 1 0 0 1-1 1H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v6a1 1 0 0 1-1 1H3", "M16.5 16.5l5 5",
        "M16.5 21.5l5-5",
    )
    val image = icon(rect(3.0, 3.0, 18.0, 18.0), circle(8.5, 8.5, 1.5), "M21 15l-5-5L5 21")

    // The Insert button (Feather "paperclip"), and its menu's sticker, microphone and music rows (Lucide).
    val paperclip = icon("M21.44 11.05l-9.19 9.19a6 6 0 0 1-8.49-8.49l9.19-9.19a4 4 0 0 1 5.66 5.66l-9.2 9.19a2 2 0 0 1-2.83-2.83l8.49-8.48")
    val sticker = icon(
        "M15.5 3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V8.5Z", "M15 3v4a2 2 0 0 0 2 2h4",
        "M8 13h.01", "M16 13h.01", "M10 16s.8 1 2 1c1.3 0 2-1 2-1",
    )
    val mic = icon("M12 2a3 3 0 0 0-3 3v7a3 3 0 0 0 6 0V5a3 3 0 0 0-3-3Z", "M19 10v2a7 7 0 0 1-14 0v-2", "M12 19v3")
    val music = icon("M9 18V5l12-2v13", circle(6.0, 18.0, 3.0), circle(18.0, 16.0, 3.0))
    // The recording menu's stop: a plain square.
    val stop = icon(rect(6.0, 6.0, 12.0, 12.0))
    // A selected pill's play and pause (Lucide "play" and "pause").
    val play = icon("M6 3l14 9-14 9Z")
    val pause = icon(rect(6.0, 4.0, 4.0, 16.0), rect(14.0, 4.0, 4.0, 16.0))
    // The player's skips: back is Lucide "rotate-ccw", forward the same arrow turned the other way.
    val skipBack = icon("M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8", "M3 3v5h5")
    val skipForward = icon("M21 12a9 9 0 1 1-9-9c2.52 0 4.93 1 6.74 2.74L21 8", "M21 3v5h-5")
    // The screenshot tool: plain scissors (Feather "scissors"), the same glyph as Cut.
    // Insert space: the page opening across a bar, one arrow up from it and one down.
    val insertSpace = icon("M4 12h16", "M12 9V3", "M8.5 6.5 12 3l3.5 3.5", "M12 15v6", "M8.5 17.5 12 21l3.5-3.5")
    val scissors = icon(circle(6.0, 6.0, 3.0), circle(6.0, 18.0, 3.0), "M20 4 8.12 15.88", "M14.47 14.48 20 20", "M8.12 8.12 12 12")

    // Shape-kind glyphs for the shape tool's kind picker (line / arrow / rect / ellipse / circle / triangle).
    val undo = icon("M9 14 4 9l5-5", "M4 9h10.5a5.5 5.5 0 0 1 5.5 5.5 5.5 5.5 0 0 1-5.5 5.5H11")
    val redo = icon("M15 14l5-5-5-5", "M20 9H9.5A5.5 5.5 0 0 0 4 14.5 5.5 5.5 0 0 0 9.5 20H13")
    val zoomIn = icon(circle(11.0, 11.0, 8.0), "M21 21l-4.35-4.35", "M11 8v6", "M8 11h6")
    val zoomOut = icon(circle(11.0, 11.0, 8.0), "M21 21l-4.35-4.35", "M8 11h6")
    val fit = icon("M8 3H5a2 2 0 0 0-2 2v3", "M21 8V5a2 2 0 0 0-2-2h-3", "M3 16v3a2 2 0 0 0 2 2h3", "M16 21h3a2 2 0 0 0 2-2v-3")
    val page = icon(rect(3.0, 3.0, 18.0, 18.0), "M12 8v8", "M8 12h8")
    // The infinite canvas (Lucide "infinity").
    val canvas = icon("M6 16c5 0 7-8 12-8a4 4 0 0 1 0 8c-5 0-7-8-12-8a4 4 0 1 0 0 8")
    // The minimap (Lucide "map").
    val map = icon(
        "M14.106 5.553a2 2 0 0 0 1.788 0l3.659-1.83A1 1 0 0 1 21 4.619v12.764a1 1 0 0 1-.553 .894l-4.553 2.277a2 2 0 0 1-1.788 0l-4.212-2.106a2 2 0 0 0-1.788 0l-3.659 1.83A1 1 0 0 1 3 19.381V6.618a1 1 0 0 1 .553-.894l4.553-2.277a2 2 0 0 1 1.788 0z",
        "M15 5.764v15", "M9 3.236v15",
    )
    val prev = icon("M15 18l-6-6 6-6")
    val next = icon("M9 18l6-6-6-6")
    val file = icon("M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8Z", "M14 2v6h6")
    val edit = icon("M11 4H4a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7", "M18.5 2.5a2.12 2.12 0 0 1 3 3L12 15l-4 1 1-4Z")
    val sidebar = icon(rect(3.0, 3.0, 18.0, 18.0), "M9 3v18")
    // The gear both bars end in, and Preferences (Lucide "settings", as redrawn in 1.x).
    val settings = icon(
        "M9.671 4.136a2.34 2.34 0 0 1 4.659 0 2.34 2.34 0 0 0 3.319 1.915 2.34 2.34 0 0 1 2.33 4.033 2.34 2.34 0 0 0 0 3.831 2.34 2.34 0 0 1-2.33 4.033 2.34 2.34 0 0 0-3.319 1.915 2.34 2.34 0 0 1-4.659 0 2.34 2.34 0 0 0-3.32-1.915 2.34 2.34 0 0 1-2.33-4.033 2.34 2.34 0 0 0 0-3.831A2.34 2.34 0 0 1 6.35 6.051a2.34 2.34 0 0 0 3.319-1.915",
        circle(12.0, 12.0, 3.0),
    )
    val autoscroll = icon("M12 3v12", "M7 10l5 5 5-5", "M5 21h14")
    val contrast = icon(circle(12.0, 12.0, 10.0), "M12 18a6 6 0 0 0 0-12z")
    val fullscreen = icon("M15 3h6v6", "M9 21H3v-6", "M21 3l-7 7", "M3 21l7-7")
    // The fit tiles: what is fitted, held in corner brackets, or an arrow run out to two walls.
    private val brackets = arrayOf("M5 7V5a2 2 0 0 1 2-2h2", "M19 3h2a2 2 0 0 1 2 2v2", "M23 17v2a2 2 0 0 1-2 2h-2", "M9 21H7a2 2 0 0 1-2-2v-2")
    val fitPage = wide(*brackets, roundRect(10.5, 7.0, 7.0, 10.0, 1.0))
    val fitWidth = wide("M4 5v14", "M24 5v14", "M8 12h12", "M11 9l-3 3 3 3", "M17 9l3 3-3 3")
    val fitHeight = wide("M7 2h14", "M7 22h14", "M14 6v12", "M11 9l3-3 3 3", "M11 15l3 3 3-3")
    val fitAll = wide(*brackets, "M9 13.5c1.5-4 3.5-4 5 0s3.5 3 5-1.5")
    val plus = icon("M12 5v14", "M5 12h14")
    val minus = icon("M5 12h14")
    // The flow bar's font-face button (Lucide "type").
    val fontFace = icon("M12 4v16", "M4 7V5a1 1 0 0 1 1-1h14a1 1 0 0 1 1 1v2", "M9 20h6")
    val trash = icon("M3 6h18", "M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6", "M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2")
    val close = icon("M18 6 6 18", "M6 6l12 12")
    val bookmark = icon("M19 21l-7-5-7 5V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2Z")
    val bookmarkFilled = solid("M19 21l-7-5-7 5V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2Z")
    val contents = icon("M16 5H3", "M16 12H3", "M16 19H3", "M21 5h.01", "M21 12h.01", "M21 19h.01")
    val thumbnails = icon(rect(3.0, 3.0, 7.0, 7.0), rect(14.0, 3.0, 7.0, 7.0), rect(3.0, 14.0, 7.0, 7.0), rect(14.0, 14.0, 7.0, 7.0))
    val lock = icon(rect(3.0, 11.0, 18.0, 11.0), "M7 11V7a5 5 0 0 1 10 0v4")
    val unlock = icon(rect(3.0, 11.0, 18.0, 11.0), "M7 11V7a5 5 0 0 1 9.9-1")
    // The straightedge. The body is wider and the graduations hang from one edge so they read at
    // the 22dp the toolbar draws; they are absolute movetos because icon() concatenates the
    // strings into one path, where a relative "m" would start from the previous subpath.
    val ruler = icon(
        "M20.6 14.2a2.6 2.6 0 0 1 0 3.7l-2.7 2.7a2.6 2.6 0 0 1-3.7 0L3.4 9.8a2.6 2.6 0 0 1 0-3.7l2.7-2.7a2.6 2.6 0 0 1 3.7 0Z",
        "M12 5.6 9.6 8", "M15.2 8.8 12.8 11.2", "M18.4 12 16 14.4",
    )
    val magicWand = icon(
        "m21.64 3.64-1.28-1.28a1.21 1.21 0 0 0-1.72 0L2.36 18.64a1.21 1.21 0 0 0 0 1.72l1.28 1.28a1.2 1.2 0 0 0 1.72 0L21.64 5.36a1.2 1.2 0 0 0 0-1.72Z",
        "M14 7 17 10", "M5 6v4", "M19 14v4", "M10 2v2", "M7 8H3", "M21 16h-4", "M11 3H9",
    )
    val bookOpen = icon(
        "M12 7v14",
        "M3 18a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1h5a4 4 0 0 1 4 4 4 4 0 0 1 4-4h5a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1h-6a3 3 0 0 0-3 3 3 3 0 0 0-3-3z",
    )
    val eye = icon("M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z", "M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6z")
    val eyeOff = icon(
        "M3 3l18 18", "M10.6 5.1A10.7 10.7 0 0 1 12 5c6.4 0 10 7 10 7a17.6 17.6 0 0 1-3.2 4",
        "M6.5 6.6C3.6 8.5 2 12 2 12s3.6 7 10 7a9.9 9.9 0 0 0 4.4-1", "M9.9 9.9a3 3 0 0 0 4.2 4.2",
    )
    // A 3D roll seen at a diagonal (turned 50 degrees, looked down on at 25), its torn tape lying out towards you.
    val tape = icon(
        "M13.48 14C13.48 10.31 10.95 6.43 7.84 5.33C4.72 4.22 2.2 6.31 2.2 10C2.2 13.68 4.72 17.56 7.84 18.67C10.95 19.77 13.48 17.68 13.48 14Z",
        "M9.81 12.7C9.81 11.41 8.93 10.05 7.84 9.66C6.75 9.28 5.87 10.01 5.87 11.3C5.87 12.59 6.75 13.95 7.84 14.33C8.93 14.72 9.81 13.99 9.81 12.7Z",
        "M16.51 15.87C19.03 14.6 19.59 10.63 17.77 7C15.94 3.37 12.41 1.45 9.89 2.72",
        "M11.15 18.57L16.51 15.87",
        "M4.53 5.42L9.89 2.72",
        "M7.84 18.67L16.3 21.67L18.22 21.58L18.08 20.77L20.01 20.68L19.87 19.87L21.8 19.78L21.66 18.97L15.03 16.62",
    )
    // Editing a table's structure (Lucide "table-config").
    val tableEdit = icon(
        "M10.6 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v5.6", "M14.305 19.53l.923-.382", "M15 3v7.6",
        "M15.229 16.852l-.924-.383", "M16.852 15.228l-.383-.923", "M16.852 20.772l-.383 .924", "M19.148 15.228l.383-.923",
        "M19.53 21.696l-.382-.924", "M20.773 16.852l.922-.383", "M20.773 19.148l.922 .383", "M9 3v18",
        circle(18.0, 18.0, 3.0),
    )

    // Two sheets, the front one rounded and clear of the viewBox edge. Duplicate is the same
    // picture plus a "+", so the pair reads as one family; bring-to-front is deliberately not a
    // third stack of squares, since three near-identical square glyphs in one bar tell you nothing.
    private const val COPY_BACK_SHEET = "M4 16a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2"
    val copy = icon(roundRect(8.0, 8.0, 14.0, 14.0, 2.0), COPY_BACK_SHEET)
    val cut = icon(circle(6.0, 6.0, 3.0), circle(6.0, 18.0, 3.0), "M20 4 8.12 15.88", "M14.47 14.48 20 20", "M8.12 8.12 12 12")
    val duplicate = icon(
        "M15 12v6", "M12 15h6", roundRect(8.0, 8.0, 14.0, 14.0, 2.0),
        "M4 16c-1.1 0-2-.9-2-2V4c0-1.1 .9-2 2-2h10c1.1 0 2 .9 2 2",
    )
    /** Bring to front: a stack of plates seen in three-quarter view. The stack is the z-order
     *  itself and the top plate is where the selection is going, with no arrow over it. */
    val front = icon(
        "M12 2.5 22 7.5 12 12.5 2 7.5Z",
        "M22 12.5 12 17.5 2 12.5",
        "M22 17.5 12 22.5 2 17.5",
    )
    // The selection menu's own rows (Lucide: flip-horizontal, flip-vertical, group, ungroup, unlink).
    val flipHorizontal = icon("M8 3H5a2 2 0 0 0-2 2v14c0 1.1.9 2 2 2h3", "M16 3h3a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-3", "M12 20v2", "M12 14v2", "M12 8v2", "M12 2v2")
    val flipVertical = icon("M21 8V5a2 2 0 0 0-2-2H5a2 2 0 0 0-2 2v3", "M21 16v3a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-3", "M4 12H2", "M10 12H8", "M16 12h-2", "M22 12h-2")
    val group = icon(
        "M3 7V5c0-1.1.9-2 2-2h2", "M17 3h2c1.1 0 2 .9 2 2v2", "M21 17v2c0 1.1-.9 2-2 2h-2", "M7 21H5c-1.1 0-2-.9-2-2v-2",
        roundRect(7.0, 7.0, 7.0, 5.0, 1.0), roundRect(10.0, 12.0, 7.0, 5.0, 1.0),
    )
    val ungroup = icon(roundRect(5.0, 4.0, 8.0, 6.0, 1.0), roundRect(11.0, 14.0, 8.0, 6.0, 1.0))
    val unlink = icon(
        "M18.84 12.25l1.72-1.71h-.02a5.004 5.004 0 0 0-.12-7.07 5.006 5.006 0 0 0-6.95 0l-1.72 1.71",
        "M5.17 11.75l-1.71 1.71a5.004 5.004 0 0 0 .12 7.07 5.006 5.006 0 0 0 6.95 0l1.71-1.71",
        "M8 2v3", "M2 8h3", "M16 19v3", "M19 16h3",
    )
    /** Two panes with a divider down the middle: opening a pair of files side by side. */
    val split = icon(roundRect(3.0, 3.0, 18.0, 18.0, 2.0), "M12 3v18")

    // The tab menu: close every other tab, close those to the right, part a split pair, swap its sides.
    val closeOthers = icon(roundRect(3.0, 3.0, 18.0, 18.0, 2.0), "M15 9l-6 6", "M9 9l6 6")
    val closeRight = icon("M17 12H3", "M11 18l6-6-6-6", "M21 5v14")
    val separate = icon(rect(2.0, 4.0, 8.0, 16.0), rect(14.0, 4.0, 8.0, 16.0))
    val tabs = icon(roundRect(2.0, 4.0, 20.0, 16.0, 2.0), "M2 9h20", "M9 4v5")
    val swapSides = icon("M8 3 4 7l4 4", "M4 7h16", "M16 21l4-4-4-4", "M20 17H4")

    // Backstage (File area) commands.
    private const val FOLDER = "M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2Z"
    val folder = icon(FOLDER)
    val folderInside = inside(FOLDER)
    val save = icon("M19 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h11l5 5v11a2 2 0 0 1-2 2Z", "M17 21v-8H7v8", "M7 3v5h8")
    val database = icon(ellipse(12.0, 5.0, 9.0, 3.0), "M3 5V19A9 3 0 0 0 21 19V5", "M3 12A9 3 0 0 0 21 12")
    val importDoc = icon(
        "M14 2v5a1 1 0 0 0 1 1h5",
        "M4 11V4a2 2 0 0 1 2-2h8a2.4 2.4 0 0 1 1.706 .706l3.588 3.588A2.4 2.4 0 0 1 20 8v12a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-1",
        "M4 15h8", "M9 18l3-3-3-3",
    )
    val exportDoc = icon("M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4", "M17 8l-5-5-5 5", "M12 3v12")
    // Save as and save to device (Lucide "download"); importing has its own file-input.
    val download = icon("M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4", "M7 10l5 5 5-5", "M12 15V3")
    // View options and Customize (Lucide "sliders-horizontal").
    val sliders = icon("M10 5H3", "M12 19H3", "M14 3v4", "M16 17v4", "M21 12h-9", "M21 19h-5", "M21 5h-7", "M8 10v4", "M8 12H3")
    // Page margins: the sheet, with L brackets marking where the content area starts on each edge.
    val margins = icon(
        roundRect(3.0, 2.0, 18.0, 20.0, 2.0),
        "M7 9.5V6h3.5", "M17 9.5V6h-3.5", "M7 14.5V18h3.5", "M17 14.5V18h-3.5",
    )
    val view = icon("M1 12s4-8 11-8 11 8 11 8-4 8-11 8-11-8-11-8Z", circle(12.0, 12.0, 3.0))
    val home = icon("M3 9l9-7 9 7v11a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2Z", "M9 22V12h6v10")
    val share = icon(
        circle(18.0, 5.0, 3.0), circle(6.0, 12.0, 3.0), circle(18.0, 19.0, 3.0), "M8.59 13.51 15.42 17.49",
        "M15.41 6.51 8.59 10.49",
    )
    val check = icon("M20 6 9 17l-5-5")
    // Pages taken out into a note of their own (Lucide "file-output").
    val extract = icon(
        "M14 2v5a1 1 0 0 0 1 1h5",
        "M4 9.344V4a2 2 0 0 1 2-2h8a2.4 2.4 0 0 1 1.706 .706l3.588 3.588A2.4 2.4 0 0 1 20 8v12a2 2 0 0 1-2 2H6a2 2 0 0 1-1.821-1.172",
        "M7 12l-3 3", "M7 18l-3-3h8",
    )
    /** Two corner brackets crossing: cutting a picture down. */
    val crop = icon("M6 2v14a2 2 0 0 0 2 2h14", "M18 22V8a2 2 0 0 0-2-2H2")
    /** A sheet standing and the same sheet lying down: a page's size and which way round it is. */
    val pageSize = icon(roundRect(6.0, 2.0, 12.0, 20.0, 2.0), roundRect(2.0, 6.0, 20.0, 12.0, 2.0))
    /** A quarter turn clockwise. */
    val rotateRight = icon("M12 5H6a2 2 0 0 0-2 2v3", "M9 8l3-3-3-3", "M4 14v4a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-2")
    /** A quarter turn anticlockwise. */
    val rotateLeft = icon(
        "M20 9V7a2 2 0 0 0-2-2h-6", "M15 2l-3 3 3 3", "M20 13v5a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2h2",
    )
    /** A half turn: two arrows chasing each other round. */
    val rotateHalf = icon(
        "M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8", "M21 3v5h-5",
        "M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16", "M8 16H3v5",
    )
    /** Six dots in two columns: a handle to drag a row by. */
    val grip = icon(
        circle(9.0, 5.0, 1.0), circle(9.0, 12.0, 1.0), circle(9.0, 19.0, 1.0),
        circle(15.0, 5.0, 1.0), circle(15.0, 12.0, 1.0), circle(15.0, 19.0, 1.0),
    )
    /** Two ticks: select every one. */
    val selectAll = icon("M18 6 7 17l-5-5", "M22 10l-7.5 7.5L13 16")
    val arrowUp = icon("M12 19V5", "M5 12l7-7 7 7")
    val arrowDown = icon("M12 5v14", "M19 12l-7 7-7-7")
    val newFolder = icon("M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2Z", "M12 11v6", "M9 14h6")
    val pin = icon(
        "M12 17v5",
        "M9 10.76a2 2 0 0 1-1.11 1.79l-1.78.9A2 2 0 0 0 5 15.24V16a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-.76a2 2 0 0 0-1.11-1.79l-1.78-.9A2 2 0 0 1 15 10.76V7a1 1 0 0 1 1-1 2 2 0 0 0 0-4H8a2 2 0 0 0 0 4 1 1 0 0 1 1 1z",
    )
    val paste = icon(
        "M12 14h8", "M16 4h2a2 2 0 0 1 2 2v2.37", "M17 17l3-3-3-3",
        "M8 4H6a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-.37", roundRect(8.0, 2.0, 8.0, 4.0, 1.0),
    )
    val more = icon(circle(12.0, 5.0, 1.0), circle(12.0, 12.0, 1.0), circle(12.0, 19.0, 1.0))
    val camera = icon(
        "M14.5 4h-5L7 7H4a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V9a2 2 0 0 0-2-2h-3l-2.5-3Z",
        circle(12.0, 13.0, 3.0),
    )
    val menu = icon("M4 6h16", "M4 12h16", "M4 18h16")
    val search = icon(circle(11.0, 11.0, 8.0), "M21 21l-4.35-4.35")

    // Explorer layouts and view options.
    val layoutGrid = icon(
        roundRect(3.0, 3.0, 7.0, 7.0, 1.0), roundRect(14.0, 3.0, 7.0, 7.0, 1.0),
        roundRect(14.0, 14.0, 7.0, 7.0, 1.0), roundRect(3.0, 14.0, 7.0, 7.0, 1.0),
    )
    // The gallery layout (Lucide "gallery-horizontal-end").
    val gallery = icon("M2 7v10", "M6 5v14", roundRect(10.0, 3.0, 12.0, 18.0, 2.0))
    val list = icon("M8 6h13", "M8 12h13", "M8 18h13", "M3 6h.01", "M3 12h.01", "M3 18h.01")
    val columns = icon(roundRect(3.0, 3.0, 18.0, 18.0, 2.0), "M9 3v18", "M15 3v18")
    val timeline = icon(
        roundRect(3.0, 4.0, 18.0, 18.0, 2.0), "M16 2v4", "M8 2v4", "M3 10h18",
        "M8 14h.01", "M12 14h.01", "M16 14h.01", "M8 18h.01", "M12 18h.01",
    )
    val sort = icon("M3 16l4 4 4-4", "M7 20V4", "M11 4h10", "M11 8h7", "M11 12h4")
    val layers = icon(
        "M12.83 2.18a2 2 0 0 0-1.66 0L2.6 6.08a1 1 0 0 0 0 1.83l8.58 3.91a2 2 0 0 0 1.66 0l8.58-3.9a1 1 0 0 0 0-1.83Z",
        "M2 12a1 1 0 0 0 .58.91l8.6 3.91a2 2 0 0 0 1.65 0l8.58-3.9A1 1 0 0 0 22 12",
        "M2 17a1 1 0 0 0 .58.91l8.6 3.91a2 2 0 0 0 1.65 0l8.58-3.9A1 1 0 0 0 22 17",
    )
    val filter = icon("M2 5h20", "M6 12h12", "M9 19h6")
    val chevronDown = icon("M6 9l6 6 6-6")
    val chevronUp = icon("M18 15l-6-6-6 6")
    val chevronRight = icon("M9 6l6 6-6 6")
    val clock = icon(circle(12.0, 12.0, 10.0), "M12 6v6l4 2")
    // The tray's items: Lucide "hourglass", "timer" and "panel-top-close", and a tomato.
    val hourglass = icon(
        "M5 22h14", "M5 2h14",
        "M17 22v-4.172a2 2 0 0 0-.586-1.414L12 12l-4.414 4.414A2 2 0 0 0 7 17.828V22",
        "M7 2v4.172a2 2 0 0 0 .586 1.414L12 12l4.414-4.414A2 2 0 0 0 17 6.172V2",
    )
    val stopwatch = icon("M10 2h4", "M12 14l3-3", circle(12.0, 14.0, 8.0))
    val pomodoro = icon(circle(12.0, 13.5, 8.0), "M12 5.5V2.5", "M12 5.5c-1.4-1.8-3.6-2.3-5.5-1.7", "M12 5.5c1.4-1.8 3.6-2.3 5.5-1.7")
    val toolbarHide = icon(roundRect(3.0, 3.0, 18.0, 18.0, 2.0), "M3 9h18", "M9 16l3-3 3 3")
    val restore = icon("M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8", "M3 3v5h5")

    // Google Drive sync: the circular arrows, and the marks a note carries.
    val sync = icon("M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8", "M21 3v5h-5", "M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16", "M8 16H3v5")
    val fromDrive = icon("M12 21v-8", "M5 16.748A7 7 0 1 1 15.71 9h1.79a4.5 4.5 0 0 1 1.5 8.742", "M9 18l3 3 3-3")
    // Kept off Drive, and ignored by sync (Lucide "cloud-off").
    val thisDevice = icon(
        "M10.94 5.274A7 7 0 0 1 15.71 10h1.79a4.5 4.5 0 0 1 4.222 6.057",
        "M18.796 18.81A4.5 4.5 0 0 1 17.5 19H9A7 7 0 0 1 5.79 5.78", "M2 2l20 20",
    )
    // The Sync page's set: where a note lives, which way it moves, and what sync did.
    val synced = icon("M17 15l-5.5 5.5L9 18", "M5.516 16.07A7 7 0 1 1 15.71 8h1.79a4.5 4.5 0 0 1 3.501 7.327")
    val cloud = icon("M7.5 18.5h10a4 4 0 0 0 .6-7.95 6 6 0 0 0-11.5 1.5A3.25 3.25 0 0 0 7.5 18.5z")
    val push = icon("M12 13v8", "M5 16.75A7 7 0 1 1 15.71 9h1.79a4.5 4.5 0 0 1 1.5 8.742", "M9 16l3-3 3 3")
    val pull = fromDrive
    val conflict = icon("M12 6h4a2 2 0 0 1 2 2v7", "M6 12v9", "M8.5 3.5l-5 5", "M8.5 8.5l-5-5", circle(18.0, 18.0, 3.0))
    val history = icon("M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8", "M3 3v5h5", "M12 7v5l4 2")
    val fetch = icon("M20 12a8 8 0 1 1-2.35-5.65", "M20 4v4h-4")
    val space = icon(
        "M10 16h.01",
        "M2.212 11.577a2 2 0 0 0-.212 .896V18a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2v-5.527a2 2 0 0 0-.212-.896L18.55 5.11A2 2 0 0 0 16.76 4H7.24a2 2 0 0 0-1.79 1.11z",
        "M21.946 12.013H2.054", "M6 16h.01",
    )
    val wifi = icon("M2.75 9.25a13 13 0 0 1 18.5 0", "M5.9 12.6a8.5 8.5 0 0 1 12.2 0", "M9.1 15.9a4 4 0 0 1 5.8 0", "M12 19.25h.01")
    val dot = solid(circle(12.0, 12.0, 3.5))
    val exclaim = icon("M12 6v8", "M12 18h.01")
    val alert = icon(circle(12.0, 12.0, 10.0), "M12 8v4", "M12 16h.01")
    val moveToFolder = icon(
        "M2 9V5a2 2 0 0 1 2-2h3.9a2 2 0 0 1 1.69.9l.81 1.2a2 2 0 0 0 1.67.9H20a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-1",
        "M2 13h10", "M9 16l3-3-3-3",
    )
    // Colour codes, box styles and covers (Lucide "swatch-book").
    val palette = icon(
        "M11 17a4 4 0 0 1-8 0V5a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2Z", "M16.7 13H19a2 2 0 0 1 2 2v4a2 2 0 0 1-2 2H7",
        "M7 17h.01", "M11 8l2.3-2.3a2.4 2.4 0 0 1 3.404 .004L18.6 7.6a2.4 2.4 0 0 1 .026 3.434L9.9 19.8",
    )
    /** A stack of pages, for a note's page count. */
    val pages = icon(
        "M20 7h-3a2 2 0 0 1-2-2V2",
        "M9 18a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h7l4 4v10a2 2 0 0 1-2 2Z",
        "M3 7.6v12.8A1.6 1.6 0 0 0 4.6 22h9.8",
    )
    /** A document with lines of text: a note that annotates a PDF. */
    val pdf = icon(
        "M15 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7Z", "M14 2v4a2 2 0 0 0 2 2h4",
        "M10 9H8", "M16 13H8", "M16 17H8",
    )
    /** The top of a page with "PDF" lettered beneath it: exporting to PDF. */
    val pdfFile = icon(
        "M4 11V4a2 2 0 0 1 2-2h9l5 5v4", "M14 2v4a2 2 0 0 0 2 2h4",
        "M4.5 21v-6h1.5a1.5 1.5 0 0 1 0 3h-1.5",
        "M10.5 15v6h1a2 2 0 0 0 2-2v-2a2 2 0 0 0-2-2Z",
        "M19.5 15h-3v6", "M16.5 18h2",
    )

    // About / feedback links.
    val info = icon(circle(12.0, 12.0, 10.0), "M12 16v-4", "M12 8h.01")
    val bug = icon(
        "M8 2l1.88 1.88", "M14.12 3.88 16 2",
        "M9 7.13v-1a3.003 3.003 0 1 1 6 0v1",
        "M12 20c-3.3 0-6-2.7-6-6v-3a4 4 0 0 1 4-4h4a4 4 0 0 1 4 4v3c0 3.3-2.7 6-6 6",
        "M12 20v-9", "M6.53 9C4.6 8.8 3 7.1 3 5", "M6 13H2",
        "M3 21c0-2.1 1.7-3.9 3.8-4", "M20.97 5c0 2.1-1.6 3.8-3.5 4",
        "M22 13h-4", "M17.2 17c2.1.1 3.8 1.9 3.8 4",
    )
    val idea = icon(
        "M15 14c.2-1 .7-1.7 1.5-2.5 1-.9 1.5-2.2 1.5-3.5A6 6 0 0 0 6 8c0 1 .2 2.2 1.5 3.5.7.7 1.3 1.5 1.5 2.5",
        "M9 18h6", "M10 22h4",
    )
    val github = icon("M9 19c-5 1.5-5-2.5-7-3m14 6v-3.87a3.37 3.37 0 0 0-.94-2.61c3.14-.35 6.44-1.54 6.44-7A5.44 5.44 0 0 0 20 4.77 5.07 5.07 0 0 0 19.91 1S18.73.65 16 2.48a13.38 13.38 0 0 0-7 0C6.27.65 5.09 1 5.09 1A5.07 5.07 0 0 0 5 4.77a5.44 5.44 0 0 0-1.5 3.78c0 5.42 3.3 6.61 6.44 7A3.37 3.37 0 0 0 9 18.13V22")
    val heart = icon("M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78Z")

    // The Preferences categories.
    // Notes: a notebook being written in, not a book being read.
    val notebook = icon(
        "M13.4 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-7.4", "M2 6h4", "M2 10h4", "M2 14h4", "M2 18h4",
        "M21.378 5.626a1 1 0 1 0-3.004-3.004l-5.01 5.012a2 2 0 0 0-.506 .854l-.837 2.87a.5 .5 0 0 0 .62 .62l2.87-.837a2 2 0 0 0 .854-.506z",
    )
    /** Light and dark: a circle, its right half filled. */
    val theme: ImageVector = ImageVector.Builder(name = "xn", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(
            pathData = PathParser().parsePathString(circle(12.0, 12.0, 9.0)).toNodes(),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2f,
        )
        .addPath(pathData = PathParser().parsePathString("M12 3a9 9 0 0 1 0 18Z").toNodes(), fill = SolidColor(Color.White))
        .build()
    /** A floating bar of tools over the lines of a page. */
    val toolbarPrefs = icon("M5 4h14a3 3 0 0 1 0 6H5a3 3 0 0 1 0-6Z", "M8 7h.01", "M12 7h.01", "M16 7h.01", "M5 15h14", "M5 19h9")
    val stylus = icon(
        "M13 21h8",
        "M21.174 6.812a1 1 0 0 0-3.986-3.987L3.842 16.174a2 2 0 0 0-.5 .83l-1.321 4.352a.5 .5 0 0 0 .623 .622l4.353-1.32a2 2 0 0 0 .83-.497z",
    )
    val touch = icon(
        "M22 14a8 8 0 0 1-8 8", "M18 11v-1a2 2 0 0 0-2-2 2 2 0 0 0-2 2", "M14 10V9a2 2 0 0 0-2-2 2 2 0 0 0-2 2v1",
        "M10 9.5V4a2 2 0 0 0-2-2 2 2 0 0 0-2 2v10",
        "M18 11a2 2 0 1 1 4 0v3a8 8 0 0 1-8 8h-2c-2.8 0-4.5-.86-5.99-2.34l-3.6-3.6a2 2 0 0 1 2.83-2.82L7 15",
    )
    val filePlus = icon(
        "M6 22a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h8a2.4 2.4 0 0 1 1.704 .706l3.588 3.588A2.4 2.4 0 0 1 20 8v12a2 2 0 0 1-2 2z",
        "M14 2v5a1 1 0 0 0 1 1h5", "M9 15h6", "M12 18v-6",
    )
    // Text and code (Lucide "case-sensitive").
    val textCode = icon("M2 16l4.039-9.69a.5 .5 0 0 1 .923 0L11 16", "M22 9v7", "M3.304 13h6.392", circle(18.5, 12.5, 3.5))
    val tablet = icon(
        "M5 4a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2h-4.4", "M7 18h.01", roundRect(3.0, 8.0, 8.0, 14.0, 2.0),
    )
}
