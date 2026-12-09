package com.xnotes.core.infinite

import com.xnotes.core.FakeTextMeasurer
import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.ConnectorEnd
import com.xnotes.core.model.ConnectorItem
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.Routing
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.Stroke
import com.xnotes.core.shapes.ShapeKind
import com.xnotes.core.stroke.Sample
import com.xnotes.core.tools.Tool
import com.xnotes.core.tools.ToolConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class InfiniteSnapshotTest {

    @Test
    fun snapshotFreezesMutableItemsAndRegluesConnectorsWhileKeepingStrokeData() {
        val doc = InfiniteDocument()
        val stroke = Stroke(Tool.PEN, ToolConfig(), listOf(Sample(0.0, 0.0, 0.5), Sample(10.0, 10.0, 0.8)))
        val shape = ShapeItem(ShapeKind.RECTANGLE, Pt(0.0, 0.0), Pt(40.0, 40.0), Rgba(0, 0, 0))
        val connector = ConnectorItem(
            Routing.STRAIGHT,
            ConnectorEnd(Pt(40.0, 20.0), shape, 1),
            ConnectorEnd(Pt(80.0, 20.0)),
            Rgba(0, 0, 0),
        )
        doc.addAll(listOf(stroke, shape, connector))

        val snap = doc.frozenSnapshotForWrite()

        // Mutate live items after snapshot.
        stroke.locked = true
        shape.end = Pt(200.0, 200.0)
        connector.end = ConnectorEnd(Pt(300.0, 300.0))

        val snapStroke = snap.items[0] as Stroke
        val snapShape = snap.items[1] as ShapeItem
        val snapConn = snap.items[2] as ConnectorItem

        assertNotSame(stroke, snapStroke)
        assertEquals(false, snapStroke.locked)
        assertEquals(2, snapStroke.sampleCount)
        assertEquals(Pt(40.0, 40.0), snapShape.end)
        assertSame(snapShape, snapConn.start.target)
        assertEquals(Pt(80.0, 20.0), snapConn.end.at)
    }
}
