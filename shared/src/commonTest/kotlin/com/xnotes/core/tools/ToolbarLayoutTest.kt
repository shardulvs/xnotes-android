package com.xnotes.core.tools

import com.xnotes.core.testkit.assertEquals
import com.xnotes.core.testkit.assertFalse
import com.xnotes.core.testkit.assertTrue
import kotlin.test.Test

class ToolbarLayoutTest {

    private fun sec(vararg items: ToolbarItem) = ToolbarSection(items.map { ToolbarEntry(it) })
    private fun ToolbarLayout.toRaw(): List<List<Pair<String, Boolean>>> =
        sections.map { s -> s.entries.map { it.item.id to it.visible } }
    private fun ToolbarLayout.items() = sections.flatMap { it.entries }.map { it.item }

    @Test fun defaultMirrorsToolbarGrouping() {
        val d = ToolbarLayout.DEFAULT
        assertEquals(9, d.sections.size)
        assertEquals(listOf(ToolbarItem.HOME, ToolbarItem.TITLE), d.sections[0].entries.map { it.item })
        assertEquals(
            listOf(ToolbarItem.PEN, ToolbarItem.HIGHLIGHTER, ToolbarItem.ERASER),
            d.sections[2].entries.map { it.item },
        )
        assertEquals(
            listOf(ToolbarItem.PAN, ToolbarItem.SELECT, ToolbarItem.LASSO, ToolbarItem.INSERT_SPACE, ToolbarItem.SCREENSHOT, ToolbarItem.AI),
            d.sections[3].entries.map { it.item },
        )
        assertEquals(
            listOf(ToolbarItem.WAND, ToolbarItem.TAPE, ToolbarItem.SHAPE, ToolbarItem.RULER, ToolbarItem.TEXT, ToolbarItem.TEXT_BOX, ToolbarItem.MARKUP),
            d.sections[4].entries.map { it.item },
        )
        assertEquals(listOf(ToolbarItem.UNDO, ToolbarItem.REDO), d.sections[7].entries.map { it.item })
        assertEquals(listOf(ToolbarItem.SEARCH), d.sections[8].entries.map { it.item })
    }

    @Test fun defaultContainsEveryItemOnce() {
        val items = ToolbarLayout.DEFAULT.items()
        assertEquals(ToolbarLayout.NOTE_ITEMS, items.toSet())
        assertEquals(ToolbarLayout.NOTE_ITEMS.size, items.size)
    }

    @Test fun defaultRoundTripsThroughRaw() {
        assertEquals(ToolbarLayout.DEFAULT, ToolbarLayout.fromRaw(ToolbarLayout.DEFAULT.toRaw()))
    }

    @Test fun emptyRawYieldsDefault() {
        assertEquals(ToolbarLayout.DEFAULT, ToolbarLayout.fromRaw(emptyList()))
        assertEquals(ToolbarLayout.DEFAULT, ToolbarLayout.fromRaw(listOf(emptyList(), emptyList())))
    }

    @Test fun unknownIdsDropped() {
        val raw = ToolbarLayout.DEFAULT.toRaw().toMutableList()
        raw[0] = listOf("frobnicate" to true) + raw[0]
        val back = ToolbarLayout.fromRaw(raw)
        assertEquals(ToolbarLayout.NOTE_ITEMS.size, back.items().size)
        assertEquals(ToolbarLayout.NOTE_ITEMS, back.items().toSet())
    }

    @Test fun duplicateIdsKeepFirst() {
        val raw = ToolbarLayout.DEFAULT.toRaw().toMutableList()
        raw[1] = raw[1] + ("pen" to true)
        val back = ToolbarLayout.fromRaw(raw)
        assertEquals(1, back.items().count { it == ToolbarItem.PEN })
    }

    @Test fun missingItemsAppendedToLastSectionVisible() {
        val raw = ToolbarLayout.DEFAULT.toRaw()
            .map { s -> s.filterNot { it.first == ToolbarItem.RULER.id || it.first == ToolbarItem.IMAGE.id } }
        val back = ToolbarLayout.fromRaw(raw)
        assertEquals(ToolbarLayout.NOTE_ITEMS, back.items().toSet())
        val last = back.sections.last().entries
        assertTrue(last.any { it.item == ToolbarItem.RULER && it.visible })
        assertTrue(last.any { it.item == ToolbarItem.IMAGE && it.visible })
    }

    @Test fun missingTextBoxSlotsInAfterText() {
        val raw = ToolbarLayout.DEFAULT.toRaw()
            .map { s -> s.filterNot { it.first == ToolbarItem.TEXT_BOX.id } }
        val back = ToolbarLayout.fromRaw(raw)
        val sec = back.sections.first { s -> s.entries.any { it.item == ToolbarItem.TEXT } }
        val items = sec.entries.map { it.item }
        assertEquals(items.indexOf(ToolbarItem.TEXT) + 1, items.indexOf(ToolbarItem.TEXT_BOX))
    }

    @Test fun missingMarkupSlotsInAfterTextBox() {
        val raw = ToolbarLayout.DEFAULT.toRaw()
            .map { s -> s.filterNot { it.first == ToolbarItem.MARKUP.id } }
        val back = ToolbarLayout.fromRaw(raw)
        val sec = back.sections.first { s -> s.entries.any { it.item == ToolbarItem.TEXT_BOX } }
        val items = sec.entries.map { it.item }
        assertEquals(items.indexOf(ToolbarItem.TEXT_BOX) + 1, items.indexOf(ToolbarItem.MARKUP))
        assertTrue(ToolbarItem.MARKUP !in ToolbarLayout.CANVAS_ITEMS)
    }

    @Test fun aStoredBarLosesThePageAndViewItems() {
        val old = listOf("page_nav", "styles", "margins", "view", "zoom", "fit", "zoom_lock", "fullscreen")
        val raw = ToolbarLayout.DEFAULT.toRaw() + listOf(old.map { it to true })
        val back = ToolbarLayout.fromRaw(raw)
        assertEquals(ToolbarLayout.NOTE_ITEMS, back.items().toSet())
        assertTrue(back.items().none { it.id in old })
        assertEquals(ToolbarLayout.DEFAULT.sections.size, back.sections.size)
    }

    @Test fun aSectionStoredEmptyStays() {
        val raw = ToolbarLayout.DEFAULT.toRaw() + listOf(emptyList())
        assertEquals(ToolbarLayout.DEFAULT.sections.size + 1, ToolbarLayout.fromRaw(raw).sections.size)
    }

    @Test fun missingTextBoxWithoutTextAppendsToLastSection() {
        val raw = ToolbarLayout.DEFAULT.toRaw()
            .map { s -> s.filterNot { it.first == ToolbarItem.TEXT_BOX.id || it.first == ToolbarItem.TEXT.id } }
            .filter { it.isNotEmpty() }
        val back = ToolbarLayout.fromRaw(raw)
        assertEquals(ToolbarLayout.NOTE_ITEMS, back.items().toSet())
        val last = back.sections.last().entries.map { it.item }
        assertEquals(last.indexOf(ToolbarItem.TEXT) + 1, last.indexOf(ToolbarItem.TEXT_BOX))
    }

    @Test fun hiddenFlagSurvivesRaw() {
        val hidden = ToolbarLayout.DEFAULT.toggleVisible(2, 0)
        assertFalse(hidden.sections[2].entries[0].visible)
        assertEquals(hidden, ToolbarLayout.fromRaw(hidden.toRaw()))
    }

    @Test fun addSectionAppendsEmpty() {
        val l = ToolbarLayout(listOf(sec(ToolbarItem.HOME))).addSection()
        assertEquals(2, l.sections.size)
        assertTrue(l.sections.last().entries.isEmpty())
    }

    @Test fun removeMiddleSectionMergesIntoPrevious() {
        val l = ToolbarLayout(listOf(sec(ToolbarItem.HOME, ToolbarItem.TITLE), sec(ToolbarItem.SIDEBAR), sec(ToolbarItem.PEN)))
        val r = l.removeSection(1)
        assertEquals(2, r.sections.size)
        assertEquals(listOf(ToolbarItem.HOME, ToolbarItem.TITLE, ToolbarItem.SIDEBAR), r.sections[0].entries.map { it.item })
    }

    @Test fun removeFirstSectionMergesIntoNext() {
        val l = ToolbarLayout(listOf(sec(ToolbarItem.HOME, ToolbarItem.TITLE), sec(ToolbarItem.SIDEBAR)))
        val r = l.removeSection(0)
        assertEquals(1, r.sections.size)
        assertEquals(listOf(ToolbarItem.HOME, ToolbarItem.TITLE, ToolbarItem.SIDEBAR), r.sections[0].entries.map { it.item })
    }

    @Test fun removeLastRemainingSectionIsNoOp() {
        val l = ToolbarLayout(listOf(sec(ToolbarItem.HOME)))
        assertEquals(l, l.removeSection(0))
    }

    @Test fun moveSectionReorders() {
        val l = ToolbarLayout(listOf(sec(ToolbarItem.HOME), sec(ToolbarItem.SIDEBAR), sec(ToolbarItem.PEN)))
        val r = l.moveSection(0, 2)
        assertEquals(listOf(ToolbarItem.HOME), r.sections.last().entries.map { it.item })
        assertEquals(listOf(ToolbarItem.SIDEBAR), r.sections[0].entries.map { it.item })
    }

    @Test fun moveItemWithinSectionClampsForwardTarget() {
        val l = ToolbarLayout(listOf(sec(ToolbarItem.HOME, ToolbarItem.TITLE, ToolbarItem.SIDEBAR)))
        val r = l.moveItem(0, 0, 0, 2)
        assertEquals(listOf(ToolbarItem.TITLE, ToolbarItem.HOME, ToolbarItem.SIDEBAR), r.sections[0].entries.map { it.item })
    }

    @Test fun moveItemAcrossSections() {
        val l = ToolbarLayout(listOf(sec(ToolbarItem.HOME, ToolbarItem.TITLE), sec(ToolbarItem.SIDEBAR)))
        val r = l.moveItem(0, 1, 1, 0)
        assertEquals(listOf(ToolbarItem.HOME), r.sections[0].entries.map { it.item })
        assertEquals(listOf(ToolbarItem.TITLE, ToolbarItem.SIDEBAR), r.sections[1].entries.map { it.item })
    }

    @Test fun toggleVisibleFlipsOnlyTarget() {
        val l = ToolbarLayout(listOf(sec(ToolbarItem.HOME, ToolbarItem.TITLE)))
        val r = l.toggleVisible(0, 0)
        assertFalse(r.sections[0].entries[0].visible)
        assertTrue(r.sections[0].entries[1].visible)
    }

    @Test fun visibleSectionsSkipsEmptyAndAllHidden() {
        val l = ToolbarLayout(
            listOf(
                sec(ToolbarItem.HOME),
                ToolbarSection(listOf(ToolbarEntry(ToolbarItem.TITLE, visible = false))),
                ToolbarSection(emptyList()),
                sec(ToolbarItem.PEN),
            ),
        )
        assertEquals(2, l.visibleSections.size)
    }

    @Test fun canvasDefaultHoldsEveryCanvasItemOnce() {
        val items = ToolbarLayout.CANVAS_DEFAULT.items()
        assertEquals(ToolbarLayout.CANVAS_ITEMS, items.toSet())
        assertEquals(ToolbarLayout.CANVAS_ITEMS.size, items.size)
    }

    @Test fun canvasMatchesNoteOrder() {
        fun common(l: ToolbarLayout, own: Set<ToolbarItem>) = l.sections
            .map { s -> s.entries.map { if (it.item == ToolbarItem.LAYERS) ToolbarItem.SIDEBAR else it.item }.filter { it !in own } }
            .filter { it.isNotEmpty() }
        val noteOnly = ToolbarLayout.NOTE_ITEMS - ToolbarLayout.CANVAS_ITEMS - ToolbarItem.SIDEBAR
        val canvasOnly = ToolbarLayout.CANVAS_ITEMS - ToolbarLayout.NOTE_ITEMS - ToolbarItem.LAYERS
        assertEquals(common(ToolbarLayout.DEFAULT, noteOnly), common(ToolbarLayout.CANVAS_DEFAULT, canvasOnly))
    }

    @Test fun anUntouchedOldCanvasBarTakesTheCurrentOrder() {
        val old = listOf(
            listOf("home", "title"),
            listOf("pen", "dashed", "calligraphy", "speed", "taper", "highlighter", "eraser"),
            listOf("pan", "select", "lasso"),
            listOf("wand", "tape", "shape", "map", "text", "text_box", "ruler", "screenshot", "ai"),
            listOf("image"), listOf("colors"), listOf("undo", "redo"), listOf("layers"),
        ).map { s -> s.map { it to true } }
        assertEquals(ToolbarLayout.CANVAS_DEFAULT, ToolbarLayout.canvasFromRaw(old))
        val arranged = old.map { s -> s.map { (id, _) -> id to (id != "ai") } }
        assertTrue(ToolbarLayout.canvasFromRaw(arranged).sections.last().entries.single().item == ToolbarItem.LAYERS)
    }

    @Test fun aBarStoredWithSeparatePensKeepsOneWhereTheFirstShownPenWas() {
        val stored = listOf(
            listOf("home" to true, "pen" to false),
            listOf("highlighter" to true, "taper" to true, "eraser" to true, "dashed" to true),
            listOf("calligraphy" to false, "speed" to false),
            listOf("pan" to true),
        )
        for ((among, fallback) in listOf(
            ToolbarLayout.NOTE_ITEMS to ToolbarLayout.DEFAULT,
            ToolbarLayout.CANVAS_ITEMS to ToolbarLayout.CANVAS_DEFAULT,
        )) {
            val back = ToolbarLayout.fromRaw(stored, among, fallback)
            assertEquals(listOf(ToolbarItem.HOME), back.sections[0].entries.map { it.item }.take(1))
            assertEquals(listOf(ToolbarItem.HIGHLIGHTER, ToolbarItem.PEN, ToolbarItem.ERASER), back.sections[1].entries.map { it.item })
            assertTrue(back.sections[1].entries[1].visible)
            assertEquals(ToolbarItem.PAN, back.sections[2].entries.first().item)
            assertEquals(among, back.items().toSet())
            assertEquals(among.size, back.items().size)
            assertEquals(back, ToolbarLayout.fromRaw(back.toRaw(), among, fallback))
        }
    }

    @Test fun aBarStoredWithEveryPenHiddenKeepsThePensHidden() {
        val stored = listOf(Tool.pens.map { it.id to false } + ("eraser" to true))
        val pens = ToolbarLayout.fromRaw(stored).sections.flatMap { it.entries }.single { it.item == ToolbarItem.PEN }
        assertFalse(pens.visible)
    }

    @Test fun theTwoBarsDoNotShareTheirOwnItems() {
        assertTrue(ToolbarItem.LAYERS !in ToolbarLayout.NOTE_ITEMS)
        assertTrue(ToolbarItem.MAP !in ToolbarLayout.NOTE_ITEMS)
        assertTrue(ToolbarItem.INSERT_SPACE !in ToolbarLayout.CANVAS_ITEMS)
        assertTrue(ToolbarItem.TEXT in ToolbarLayout.CANVAS_ITEMS)
        assertTrue(ToolbarItem.TEXT_BOX in ToolbarLayout.CANVAS_ITEMS)
        assertTrue(ToolbarItem.RULER in ToolbarLayout.CANVAS_ITEMS)
        assertTrue(ToolbarItem.SCREENSHOT in ToolbarLayout.CANVAS_ITEMS)
    }

    @Test fun aStoredCanvasBarLosesItsViewItems() {
        val old = listOf("styles", "waypoints", "minimap", "zoom", "fit", "zoom_lock")
        val raw = ToolbarLayout.CANVAS_DEFAULT.toRaw() + listOf(old.map { it to true })
        val back = ToolbarLayout.fromRaw(raw, ToolbarLayout.CANVAS_ITEMS, ToolbarLayout.CANVAS_DEFAULT)
        assertEquals(ToolbarLayout.CANVAS_ITEMS, back.items().toSet())
        assertTrue(back.items().none { it.id in old })
    }

    @Test fun theCanvasDefaultRoundTripsThroughRaw() {
        assertEquals(
            ToolbarLayout.CANVAS_DEFAULT,
            ToolbarLayout.fromRaw(
                ToolbarLayout.CANVAS_DEFAULT.toRaw(),
                ToolbarLayout.CANVAS_ITEMS,
                ToolbarLayout.CANVAS_DEFAULT,
            ),
        )
    }

    @Test fun aCanvasLayoutDropsWhatBelongsToTheOtherBar() {
        val back = ToolbarLayout.fromRaw(
            ToolbarLayout.DEFAULT.toRaw(),
            ToolbarLayout.CANVAS_ITEMS,
            ToolbarLayout.CANVAS_DEFAULT,
        )
        assertEquals(ToolbarLayout.CANVAS_ITEMS, back.items().toSet())
    }

    @Test fun aCanvasLayoutStoredBeforeAnItemExistedGrowsIt() {
        val raw = ToolbarLayout.CANVAS_DEFAULT.toRaw()
            .map { s -> s.filterNot { it.first == ToolbarItem.IMAGE.id } }
        val back = ToolbarLayout.fromRaw(raw, ToolbarLayout.CANVAS_ITEMS, ToolbarLayout.CANVAS_DEFAULT)
        assertEquals(ToolbarLayout.CANVAS_ITEMS, back.items().toSet())
        assertTrue(back.sections.last().entries.any { it.item == ToolbarItem.IMAGE && it.visible })
    }

    @Test fun anEmptyCanvasLayoutFallsBackToTheCanvasDefault() {
        assertEquals(
            ToolbarLayout.CANVAS_DEFAULT,
            ToolbarLayout.fromRaw(emptyList(), ToolbarLayout.CANVAS_ITEMS, ToolbarLayout.CANVAS_DEFAULT),
        )
    }

    @Test fun missingTapeSlotsInRightAfterTheWandOnBothBars() {
        val note = ToolbarLayout.fromRaw(listOf(listOf("pen" to true, "wand" to false, "shape" to true)))
        val noteItems = note.items()
        assertEquals(noteItems.indexOf(ToolbarItem.WAND) + 1, noteItems.indexOf(ToolbarItem.TAPE))
        assertTrue(note.sections.flatMap { it.entries }.single { it.item == ToolbarItem.TAPE }.visible)
        val canvas = ToolbarLayout.fromRaw(listOf(listOf("wand" to true, "shape" to true)), ToolbarLayout.CANVAS_ITEMS, ToolbarLayout.CANVAS_DEFAULT)
        assertEquals(listOf(ToolbarItem.WAND, ToolbarItem.TAPE, ToolbarItem.SHAPE), canvas.items().take(3))
    }

    @Test fun bothDefaultsSetTapeRightAfterTheWand() {
        for (d in listOf(ToolbarLayout.DEFAULT, ToolbarLayout.CANVAS_DEFAULT)) {
            val items = d.items()
            assertEquals(items.indexOf(ToolbarItem.WAND) + 1, items.indexOf(ToolbarItem.TAPE))
        }
        assertTrue(ToolbarItem.TAPE in ToolbarLayout.CANVAS_ITEMS)
    }

    @Test fun insertSpaceSlotsInRightAfterTheLassoOnTheNoteBarOnly() {
        val note = ToolbarLayout.fromRaw(listOf(listOf("pan" to true, "lasso" to true, "screenshot" to true)))
        val items = note.items()
        assertEquals(items.indexOf(ToolbarItem.LASSO) + 1, items.indexOf(ToolbarItem.INSERT_SPACE))
        assertTrue(ToolbarItem.INSERT_SPACE !in ToolbarLayout.CANVAS_ITEMS)
        assertTrue(ToolbarItem.INSERT_SPACE !in ToolbarLayout.CANVAS_DEFAULT.items())
        val canvas = ToolbarLayout.fromRaw(listOf(listOf("lasso" to true, "insert_space" to true)), ToolbarLayout.CANVAS_ITEMS, ToolbarLayout.CANVAS_DEFAULT)
        assertTrue(ToolbarItem.INSERT_SPACE !in canvas.items())
    }

    @Test fun aiButtonAppearsOnBothBarsAndSlotsInAfterScreenshot() {
        assertTrue(ToolbarItem.AI in ToolbarLayout.NOTE_ITEMS)
        assertTrue(ToolbarItem.AI in ToolbarLayout.CANVAS_ITEMS)
        assertTrue(ToolbarItem.AI in ToolbarLayout.DEFAULT.items())
        assertTrue(ToolbarItem.AI in ToolbarLayout.CANVAS_DEFAULT.items())
        val note = ToolbarLayout.fromRaw(listOf(listOf("pen" to true, "screenshot" to true, "shape" to true)))
        val noteItems = note.items()
        assertEquals(noteItems.indexOf(ToolbarItem.SCREENSHOT) + 1, noteItems.indexOf(ToolbarItem.AI))
        assertTrue(note.sections.flatMap { it.entries }.single { it.item == ToolbarItem.AI }.visible)
        val canvas = ToolbarLayout.fromRaw(
            listOf(listOf("pen" to true, "screenshot" to true, "image" to true)),
            ToolbarLayout.CANVAS_ITEMS,
            ToolbarLayout.CANVAS_DEFAULT,
        )
        val canvasItems = canvas.items()
        assertEquals(canvasItems.indexOf(ToolbarItem.SCREENSHOT) + 1, canvasItems.indexOf(ToolbarItem.AI))
        assertTrue(canvas.sections.flatMap { it.entries }.single { it.item == ToolbarItem.AI }.visible)
    }

    @Test fun searchJoinsAStoredNoteBarLastInASectionOfItsOwn() {
        val note = ToolbarLayout.fromRaw(listOf(listOf("pen" to true), listOf("undo" to true, "redo" to true)))
        assertEquals(listOf(ToolbarItem.SEARCH), note.sections.last().entries.map { it.item })
        assertTrue(ToolbarItem.SEARCH !in ToolbarLayout.CANVAS_ITEMS)
    }
}
