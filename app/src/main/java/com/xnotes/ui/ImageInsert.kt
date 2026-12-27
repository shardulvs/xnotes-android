package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.geometry.Rect
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import java.io.File
import kotlin.math.ceil
import kotlin.math.sqrt

/** How large a picked image lands. The file itself is kept byte for byte either way. */
enum class ImageInsertSize {
    /** Scaled to sit comfortably on the page or in the current canvas view. */
    FIT,

    /** At the image's own pixel size, shrunk only where that would not fit. */
    ORIGINAL,
}

/** How several picked images are arranged. */
enum class ImageInsertLayout {
    /** Tiled in a grid on the current page, or in the current canvas view. */
    GRID,

    /** One image to a page, the new pages following the current one. Paged notes only. */
    PAGE_EACH,
}

/** The choices the insert dialog asks about, remembered for the next pick. */
data class ImageInsertOptions(
    val size: ImageInsertSize = ImageInsertSize.FIT,
    val layout: ImageInsertLayout = ImageInsertLayout.GRID,
)

/**
 * An image copied into the note's image folder and probed, ready to place. The bytes are the
 * picked file's own: nothing re-encodes them on the way in, whichever size was chosen.
 */
class StagedImage(val file: File, val width: Int, val height: Int, val turn: Int) {
    /** The size it shows at once its EXIF turn is applied. */
    val shownWidth: Int get() = if (turn % 180 != 0) height else width
    val shownHeight: Int get() = if (turn % 180 != 0) width else height
}

/**
 * Where [images] land tiled inside [area], in the order given, each centred in its cell and
 * keeping its shape. A [ImageInsertSize.FIT] image fills its cell, growing past its pixels if
 * the cell is larger; an [ImageInsertSize.ORIGINAL] one never grows past them.
 */
fun imageGridRects(images: List<StagedImage>, area: Rect, gap: Double, size: ImageInsertSize): List<Rect> {
    if (images.isEmpty() || area.w <= 0 || area.h <= 0) return emptyList()
    val n = images.size
    // As square a grid as the area's shape allows, so a wide page gets more columns than rows.
    val cols = ceil(sqrt(n * area.w / area.h)).toInt().coerceIn(1, n)
    val rows = ceil(n.toDouble() / cols).toInt()
    val cellW = ((area.w - gap * (cols + 1)) / cols).coerceAtLeast(1.0)
    val cellH = ((area.h - gap * (rows + 1)) / rows).coerceAtLeast(1.0)
    return images.mapIndexed { i, image ->
        val iw = image.shownWidth.toDouble()
        val ih = image.shownHeight.toDouble()
        val fit = minOf(cellW / iw, cellH / ih)
        val scale = if (size == ImageInsertSize.ORIGINAL) minOf(1.0, fit) else fit
        val w = iw * scale
        val h = ih * scale
        val cellX = area.left + gap + (i % cols) * (cellW + gap)
        val cellY = area.top + gap + (i / cols) * (cellH + gap)
        Rect(cellX + (cellW - w) / 2.0, cellY + (cellH - h) / 2.0, w, h)
    }
}

/**
 * Asked once images are picked: how large they land, and — when there are several and the note
 * has pages — whether they tile together or take a page each.
 */
@Composable
internal fun ImageInsertDialog(
    count: Int,
    allowPageEach: Boolean,
    initial: ImageInsertOptions,
    onDismiss: () -> Unit,
    onConfirm: (ImageInsertOptions) -> Unit,
) {
    var size by remember { mutableStateOf(initial.size) }
    var layout by remember {
        mutableStateOf(if (allowPageEach) initial.layout else ImageInsertLayout.GRID)
    }
    SheetDialog(
        title = stringResource(R.string.insert_image),
        onDismiss = onDismiss,
        width = 360.dp,
        text = pluralStringResource(R.plurals.insert_images_selected, count, count),
        gap = 8.dp,
        foot = {
            ConfirmButtons(stringResource(R.string.insert), onDismiss) {
                onConfirm(ImageInsertOptions(size, layout))
            }
        },
    ) {
        InsertSectionLabel(stringResource(R.string.insert_image_size))
        InsertOption(
            title = stringResource(R.string.insert_image_fit),
            detail = stringResource(R.string.insert_image_fit_detail),
            selected = size == ImageInsertSize.FIT,
        ) { size = ImageInsertSize.FIT }
        InsertOption(
            title = stringResource(R.string.insert_image_original),
            detail = stringResource(R.string.insert_image_original_detail),
            selected = size == ImageInsertSize.ORIGINAL,
        ) { size = ImageInsertSize.ORIGINAL }
        if (count > 1 && allowPageEach) {
            InsertSectionLabel(stringResource(R.string.insert_image_layout))
            InsertOption(
                title = stringResource(R.string.insert_image_grid),
                detail = stringResource(R.string.insert_image_grid_detail),
                selected = layout == ImageInsertLayout.GRID,
            ) { layout = ImageInsertLayout.GRID }
            InsertOption(
                title = stringResource(R.string.insert_image_page_each),
                detail = stringResource(R.string.insert_image_page_each_detail),
                selected = layout == ImageInsertLayout.PAGE_EACH,
            ) { layout = ImageInsertLayout.PAGE_EACH }
        }
        Text(
            stringResource(R.string.insert_image_original_note),
            color = LocalPalette.current.textDim.toComposeColor(),
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun InsertSectionLabel(label: String) {
    Text(
        label,
        color = LocalPalette.current.textDim.toComposeColor(),
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 10.dp, top = 6.dp),
    )
}

/** One answer of the insert dialog: a radio dot beside what it does and what that means. */
@Composable
private fun InsertOption(title: String, detail: String, selected: Boolean, onPick: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(panelColors().card)
            .then(
                if (selected) Modifier.border(1.5.dp, palette.accent.toComposeColor(), MaterialTheme.shapes.medium)
                else Modifier,
            )
            .clickable(role = Role.RadioButton, onClick = onPick)
            .padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(20.dp)
                .clip(CircleShape)
                .border(
                    2.dp,
                    if (selected) palette.accent.toComposeColor() else palette.textDim.toComposeColor(),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(palette.accent.toComposeColor()),
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = palette.text.toComposeColor(), fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(detail, color = palette.textDim.toComposeColor(), fontSize = 13.sp)
        }
    }
}
