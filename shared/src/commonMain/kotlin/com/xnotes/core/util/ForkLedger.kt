package com.xnotes.core.util

class ForkLedger {
    private val lock = CoreLock()

    private class Forward(val to: String, val owner: CoreWeakReference<Any>)

    private class Named(val stem: String, val base: String)

    private val forwards = HashMap<String, Forward>()
    private val names = HashMap<String, Named>()

    fun target(uri: String, owner: Any): String = lock.locked {
        var at = uri
        repeat(forwards.size) {
            val next = forwards[at]?.takeIf { it.owner.get() === owner } ?: return at
            at = next.to
        }
        return at
    }

    fun base(uri: String, stem: String): String = lock.locked { names[uri]?.takeIf { it.stem == stem }?.base ?: stem }

    fun record(from: String, to: String, owner: Any, stem: String, base: String) = lock.locked {
        forwards.remove(to) // a uri reused by this new file must not still forward elsewhere
        forwards[from] = Forward(to, CoreWeakReference(owner))
        names[to] = Named(stem, base)
    }
}
