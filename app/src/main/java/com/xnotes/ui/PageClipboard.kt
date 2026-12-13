package com.xnotes.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xnotes.core.model.Document
import com.xnotes.core.model.PageCargo
import java.io.File
import java.lang.ref.WeakReference

internal object PageClipboard {

    class Clip(
        val cargo: PageCargo,
        private val from: WeakReference<Document>,
        val sourcePdf: File?,
        val cut: Boolean,
    ) {
        fun isFrom(doc: Document): Boolean = from.get() === doc

        internal var users = 0
        internal var released = false

        internal fun deleteFiles() {
            sourcePdf?.delete()
            cargo.pdf?.delete()
        }
    }

    var clip by mutableStateOf<Clip?>(null)
        private set

    fun put(next: Clip?) {
        val old = clip
        clip = next
        if (old != null) synchronized(this) {
            old.released = true
            if (old.users == 0) old.deleteFiles()
        }
    }

    fun use(c: Clip) = synchronized(this) { c.users++ }

    fun done(c: Clip) = synchronized(this) {
        c.users--
        if (c.users == 0 && c.released) c.deleteFiles()
    }
}
