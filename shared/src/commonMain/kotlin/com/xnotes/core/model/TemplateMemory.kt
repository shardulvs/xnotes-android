package com.xnotes.core.model

class TemplateMemory {
    private val note = HashMap<String, TemplateSettings>()
    private val perPage = HashMap<Page, HashMap<String, TemplateSettings>>()

    class NoteChange(val style: PageStyle, val pages: Map<Page, PageStyle>)

    fun pickForNote(doc: Document, key: String): NoteChange {
        val from = doc.style.template ?: PageTemplates.NONE
        if (from == key) return NoteChange(doc.style.copy(template = key), emptyMap())
        return NoteChange(doc.style.withTemplate(key, PageTemplates.NONE, note), followers(doc, from, key))
    }

    fun resetNote(doc: Document): NoteChange {
        note.clear()
        perPage.clear()
        val pages = doc.pages.filter { it.style.template == null && !it.style.settings.isEmpty }
        return NoteChange(PageStyle(), pages.associateWith { it.style.withSettings(TemplateSettings()) })
    }

    fun pickForPage(doc: Document, page: Page, key: String?): PageStyle =
        page.style.withTemplate(key, doc.style.template ?: PageTemplates.NONE, perPage.getOrPut(page) { HashMap() })

    fun recall(page: Page?, key: String): TemplateSettings? = (if (page == null) note else perPage[page])?.get(key)

    private fun followers(doc: Document, from: String, to: String): Map<Page, PageStyle> {
        val out = LinkedHashMap<Page, PageStyle>()
        for (p in doc.pages) {
            if (p.style.template != null) continue
            val own = p.style.settings
            if (own.isEmpty && p !in perPage) continue
            val next = perPage.getOrPut(p) { HashMap() }.swap(from, own, to)
            if (next != own) out[p] = p.style.withSettings(next)
        }
        return out
    }
}

fun PageStyle.withTemplate(key: String?, inherited: String, kept: MutableMap<String, TemplateSettings>): PageStyle {
    val from = template ?: inherited
    val to = key ?: inherited
    if (from == to) return copy(template = key)
    return copy(template = key).withSettings(kept.swap(from, settings, to))
}

private fun MutableMap<String, TemplateSettings>.swap(from: String, s: TemplateSettings, to: String): TemplateSettings {
    if (s.isEmpty) remove(from) else this[from] = s
    return this[to] ?: TemplateSettings()
}
