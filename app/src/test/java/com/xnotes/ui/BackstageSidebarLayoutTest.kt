package com.xnotes.ui

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xnotes.R
import com.xnotes.ui.theme.Palette
import com.xnotes.ui.theme.XnotesTheme
import kotlin.math.abs
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Guards the wide-screen floating sidebar and collapsed rail geometry so the sheet's inner content
 * width stays aligned with the sheet (slot width minus the 8 dp leading margin):
 * - Collapsed rail icons and pills sit dead-centre inside the floating sheet.
 * - Expanded selection pills (commands and folder rows) have equal left/right inset inside the sheet.
 * - The collapse arrow button stays inside the sheet, aligned with the rows' right inset.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackstageSidebarLayoutTest {

    private val sheetMarginDp = 8f
    private val railSlotDp = 80f
    private val sidebarSlotDp = 264f
    private val rowInsetDp = 8f

    private fun testNav(homeSelected: Boolean = true) = SidebarNav(
        allowSplits = true,
        view = BackstageView.HOME,
        homeSelected = homeSelected,
        recent = false,
        onRecent = {},
        colors = emptyList(),
        activeColor = null,
        pins = emptyList(),
        activePin = -1,
        trashCount = 3,
        onHome = {},
        onSelectView = {},
        onOpenColor = {},
        onRenameColor = {},
        onForgetColor = {},
        onOpenPin = {},
        onUnpin = {},
    )

    private fun renderSheet(
        railed: Boolean,
        slotWidth: Dp,
        folderTree: @Composable () -> Unit = {},
        check: (activity: ComponentActivity, density: Float, nodes: List<SemanticsNode>) -> Unit,
    ) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            val view = ComposeView(activity).apply {
                setContent {
                    XnotesTheme(Palette.DEFAULT) {
                        Box(Modifier.fillMaxSize()) {
                            BackstageFloatingSheet(
                                railed = railed,
                                width = { slotWidth },
                                nav = testNav(),
                                folderTree = folderTree,
                                onSetRailed = {},
                            )
                        }
                    }
                }
            }
            activity.setContentView(view)
            val widthSpec = View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY)
            val heightSpec = View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)
            view.measure(widthSpec, heightSpec)
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            shadowOf(Looper.getMainLooper()).idle()

            val rootNode = findRootSemanticsNode(view)
            assertNotNull("Expected AndroidComposeView semantics root", rootNode)
            val allNodes = collectNodes(rootNode!!)
            check(activity, activity.resources.displayMetrics.density, allNodes)
        } finally {
            controller.destroy()
        }
    }

    private fun findRootSemanticsNode(view: View): SemanticsNode? {
        if (view.javaClass.simpleName == "AndroidComposeView") {
            val owner = view.javaClass.getMethod("getSemanticsOwner").invoke(view)
            val method = owner.javaClass.getMethod("getUnmergedRootSemanticsNode")
            return method.invoke(owner) as SemanticsNode
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findRootSemanticsNode(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun collectNodes(node: SemanticsNode): List<SemanticsNode> = buildList {
        add(node)
        for (child in node.children) addAll(collectNodes(child))
    }

    private fun List<SemanticsNode>.byDescription(desc: String): SemanticsNode? = firstOrNull { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it == desc } == true
    }

    private fun List<SemanticsNode>.byText(text: String): SemanticsNode? = firstOrNull { node ->
        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true
    }

    private fun assertNearDp(label: String, expectedDp: Float, actualPx: Float, density: Float, toleranceDp: Float = 1f) {
        val actualDp = actualPx / density
        assertTrue(
            "$label: expected ${expectedDp}dp (±${toleranceDp}dp), was ${actualDp}dp",
            abs(actualDp - expectedDp) <= toleranceDp,
        )
    }

    private fun assertCenteredInSheet(label: String, bounds: Rect, sheetLeftDp: Float, sheetRightDp: Float, density: Float) {
        val leftGapDp = bounds.left / density - sheetLeftDp
        val rightGapDp = sheetRightDp - bounds.right / density
        assertTrue(
            "$label should be horizontally centred inside [${sheetLeftDp}dp..${sheetRightDp}dp], " +
                "but leftGap=${leftGapDp}dp vs rightGap=${rightGapDp}dp (bounds=${bounds.left / density}..${bounds.right / density})",
            abs(leftGapDp - rightGapDp) <= 1f,
        )
    }

    @Test
    fun collapsedRailIconsAreCenteredInsideFloatingSheet() {
        renderSheet(railed = true, slotWidth = railSlotDp.dp) { activity, density, nodes ->
            val expand = nodes.byDescription(activity.getString(R.string.expand_sidebar))
            val home = nodes.byDescription(activity.getString(R.string.home))
            val prefs = nodes.byDescription(activity.getString(R.string.preferences))
            assertNotNull("Expand button icon should exist", expand)
            assertNotNull("Home rail icon should exist", home)
            assertNotNull("Preferences rail icon should exist", prefs)

            assertCenteredInSheet("Expand icon", expand!!.boundsInRoot, sheetMarginDp, railSlotDp, density)
            assertCenteredInSheet("Home rail icon", home!!.boundsInRoot, sheetMarginDp, railSlotDp, density)
            assertCenteredInSheet("Preferences rail icon", prefs!!.boundsInRoot, sheetMarginDp, railSlotDp, density)
        }
    }

    @Test
    fun expandedSidebarSelectionPillAndCollapseArrowAreSymmetricInsideFloatingSheet() {
        renderSheet(
            railed = false,
            slotWidth = sidebarSlotDp.dp,
            folderTree = {
                Row(
                    Modifier
                        .sidebarRow(selected = true)
                        .semantics { contentDescription = "test-folder-row" }
                        .clickable {},
                ) {
                    Text("Notes")
                }
            },
        ) { activity, density, nodes ->
            val homeText = nodes.byText(activity.getString(R.string.home))
            assertNotNull("Home label should exist", homeText)
            val homeRow = generateSequence(homeText!!.parent) { it.parent }
                .firstOrNull { it.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick) }
            assertNotNull("Clickable Home row should exist", homeRow)

            val homeBounds = homeRow!!.boundsInRoot
            assertNearDp("Home row left edge", sheetMarginDp + rowInsetDp, homeBounds.left, density)
            assertNearDp("Home row right edge", sidebarSlotDp - rowInsetDp, homeBounds.right, density)
            assertCenteredInSheet("Home selection pill", homeBounds, sheetMarginDp, sidebarSlotDp, density)

            val folderRow = nodes.byDescription("test-folder-row")
            assertNotNull("Folder row should exist", folderRow)
            assertCenteredInSheet("Folder selection pill", folderRow!!.boundsInRoot, sheetMarginDp, sidebarSlotDp, density)

            val title = nodes.byText("xnotes")
            val collapseIcon = nodes.byDescription(activity.getString(R.string.collapse_sidebar))
            assertNotNull("Sidebar title should exist", title)
            assertNotNull("Collapse arrow icon should exist", collapseIcon)
            val collapseButton = generateSequence(collapseIcon!!.parent) { it.parent }
                .firstOrNull { it.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick) }
            assertNotNull("Collapse IconButton should exist", collapseButton)

            // Material 3 IconButton draws a 40 dp visual circle centered inside its 48 dp touch target
            // (4 dp inset on each side), so with end = 8 dp the visual circle ends at slot - 12 dp and
            // the 48 dp touch target ends flush with the 8 dp row inset.
            assertNearDp("Collapse button visual right edge", sidebarSlotDp - rowInsetDp - 4f, collapseButton!!.boundsInRoot.right, density)
            val titleLeftInsetDp = title!!.boundsInRoot.left / density - sheetMarginDp
            val arrowRightInsetDp = sidebarSlotDp - collapseIcon.boundsInRoot.right / density
            assertTrue(
                "Collapse arrow right inset (${arrowRightInsetDp}dp) should balance title left inset (${titleLeftInsetDp}dp)",
                abs(arrowRightInsetDp - titleLeftInsetDp) <= 2f,
            )
        }
    }
}
