package com.xnotes.pen

import com.xnotes.ui.Editor

internal fun Editor.typeInOpenBox(text: String) {
    flowText.replaceExternal(flowText.selection, text)
}
