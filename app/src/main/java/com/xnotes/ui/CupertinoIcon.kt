package com.xnotes.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import com.xnotes.R

internal object CupertinoGlyph {
    const val CREATE = 0xF417
}

private val cupertinoIcons = FontFamily(Font(R.font.cupertino_icons, FontWeight.Normal))

@Composable
internal fun CupertinoIcon(
    glyph: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: TextUnit = 24.sp,
) {
    Text(
        text = String(Character.toChars(glyph)),
        modifier = modifier.clearAndSetSemantics {
            if (contentDescription != null) this.contentDescription = contentDescription
        },
        color = LocalContentColor.current,
        fontFamily = cupertinoIcons,
        fontSize = size,
        lineHeight = size,
        textAlign = TextAlign.Center,
    )
}
