package com.xnotes.core.model

import com.xnotes.core.util.CoreLock
import com.xnotes.core.util.locked
import kotlin.concurrent.Volatile

class ReferenceIdentity {
    private val lock = CoreLock()
    @Volatile private var value:String?=null
    val id:String? get()=value

    internal fun assign():String = lock.locked { value ?: com.xnotes.kio.Uuids.random().also {value=it} }
    fun restore(id:String) = lock.locked {
        requireUuid(id)
        check(value==null || value==id) {"Cannot replace an established reference identity"}
        value=id
    }
    companion object {
        fun requireUuid(id:String) {require(com.xnotes.kio.Uuids.isValid(id) && id==id.lowercase()) {"Invalid reference UUID"}}
    }
}

object ReferenceAnchors {
    const val MAX_TARGETS=200_000
    fun validateForWrite(doc:Document) {
        doc.pageReferenceScope?.takeIf {it.parent!=null}?.let {scope->
            check(doc.identity.documentId==scope.documentId) {"Document identity differs from its copy scope"}
            if(doc.hasReferenceAnchors) require(doc.pages.all {it.referenceBinding.scope===scope}) {"Pages must be prepared before writing a copied document"}
        }
        if(!doc.hasReferenceAnchors) return
        require(doc.pages.isNotEmpty()) {"Referenced note must contain a page"}
        validatePages(doc.pages)
    }
    private fun validatePages(pages:List<Page>) {
        val seen=hashSetOf<String>()
        for(page in pages) {
            val id=requireNotNull(page.referenceIdentity.id) {"Missing page reference identity"}
            require(seen.add(id)) {"Duplicate page reference identity or membership"}
            require(seen.size<=MAX_TARGETS) {"Page reference limit exceeded"}
        }
    }
}

fun Document.enableReferenceAnchors() {prepareScopedReferenceAnchors();hasReferenceAnchors=true}

fun Document.prepareReferenceAnchors() {
    pageReferenceScope?.takeIf {it.parent!=null}?.let {check(identity.documentId==it.documentId) {"Document identity differs from its copy scope"}}
    if(hasReferenceAnchors) prepareScopedReferenceAnchors()
    else bindRootReferenceScope()
}

fun Document.bindRootReferenceScope() {
    if(pageReferenceScope==null) pageReferenceScope=PageReferenceScope.root(identity.documentId)
}
