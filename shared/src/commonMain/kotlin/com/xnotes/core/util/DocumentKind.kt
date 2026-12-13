package com.xnotes.core.util

enum class DocumentKind(val extension: String) {
    NOTE("xnote"),

    CANVAS("xcanvas"),

    SPLIT("xsplit"),

    MIND_MAP("xmap"),

    PDF("pdf"),
    ;

    val suffix: String get() = ".$extension"

    companion object {
        const val PDF_DOCUMENTS_ENABLED = false

        private val named: List<DocumentKind> = entries.filter { PDF_DOCUMENTS_ENABLED || it != PDF }

        fun ofName(name: String): DocumentKind? =
            named.firstOrNull { name.endsWith(it.suffix, ignoreCase = true) }

        fun isDocument(name: String): Boolean = ofName(name) != null

        fun stripSuffix(name: String): String {
            val kind = ofName(name) ?: return name
            return name.dropLast(kind.suffix.length)
        }

        fun withSuffix(name: String, kind: DocumentKind): String =
            if (name.endsWith(kind.suffix, ignoreCase = true)) name else "$name${kind.suffix}"
    }
}
