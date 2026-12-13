package com.xnotes.core.util

object ExportZip {

    class Node(
        val name: String,
        val key: String,
        val source: String,
        val isDir: Boolean,
        val children: List<Node> = emptyList(),
    )

    data class Entry(val path: String, val source: String?, val name: String)

    fun plan(picked: List<Node>): List<Entry> {
        // A pick that sits inside another picked folder lands only there.
        val inside = HashSet<String>()
        for (n in picked) if (n.isDir) collectKeys(n.children, inside)
        val seen = HashSet<String>()
        val tops = picked.filter { it.key !in inside && seen.add(it.key) }
        return ArrayList<Entry>().also { place(tops, "", it) }
    }

    private fun collectKeys(nodes: List<Node>, into: MutableSet<String>) {
        for (n in nodes) {
            into.add(n.key)
            if (n.isDir) collectKeys(n.children, into)
        }
    }

    private fun place(nodes: List<Node>, prefix: String, out: MutableList<Entry>) {
        val taken = HashSet<String>()
        for (n in nodes.sortedWith(compareBy<Node>({ !it.isDir }, { it.name.lowercase() }, { it.name }))) {
            if (n.isDir) {
                val dir = "$prefix${unique(segment(n.name), "", taken)}/"
                out.add(Entry(dir, null, n.name))
                place(n.children, dir, out)
            } else {
                out.add(Entry(prefix + unique(segment(DocumentKind.stripSuffix(n.name)), ".pdf", taken), n.source, n.name))
            }
        }
    }

    private fun unique(stem: String, ext: String, taken: MutableSet<String>): String {
        var name = "$stem$ext"
        var n = 2
        while (!taken.add(name.lowercase())) name = "$stem (${n++})$ext"
        return name
    }

    private fun segment(name: String): String {
        val s = buildString { for (c in name) append(if (c == '/' || c == '\\' || c < ' ') '_' else c) }
        return if (s.isBlank() || s == "." || s == "..") "_" else s
    }
}
