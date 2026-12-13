package com.xnotes.core.pdf

class OutlineNode<T>(val value: T, val kids: List<OutlineNode<T>> = emptyList())

object Outline {

    fun <T> nest(items: List<T>, level: (T) -> Int): List<OutlineNode<T>> {
        class Open(val value: T, val level: Int) {
            val kids = mutableListOf<Open>()
        }
        fun done(o: Open): OutlineNode<T> = OutlineNode(o.value, o.kids.map { done(it) })
        val roots = mutableListOf<Open>()
        val stack = ArrayList<Open>()
        for (item in items) {
            val o = Open(item, level(item))
            while (stack.isNotEmpty() && stack.last().level >= o.level) stack.removeAt(stack.size - 1)
            (stack.lastOrNull()?.kids ?: roots) += o
            stack += o
        }
        return roots.map { done(it) }
    }

    fun <T, R> remap(nodes: List<OutlineNode<T>>, keep: (T) -> R?): List<OutlineNode<R>> = nodes.flatMap { n ->
        val kids = remap(n.kids, keep)
        val value = keep(n.value)
        if (value == null) kids else listOf(OutlineNode(value, kids))
    }

    fun pageMap(sources: List<Int?>): Map<Int, Int> {
        val out = HashMap<Int, Int>()
        for ((i, s) in sources.withIndex()) if (s != null && s !in out) out[s] = i
        return out
    }
}
