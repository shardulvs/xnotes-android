package com.xnotes.storage

import com.xnotes.core.infinite.InfiniteDocument
import com.xnotes.core.model.Document
import com.xnotes.core.model.ReferenceIdentity
import com.xnotes.core.util.DocumentKind

data class NativeReferenceTarget(val documentId:String,val pageId:String?=null,val requiredKind:DocumentKind?=null) {
    init {
        ReferenceIdentity.requireUuid(documentId);pageId?.let(ReferenceIdentity::requireUuid)
        require(requiredKind==null || requiredKind==DocumentKind.NOTE || requiredKind==DocumentKind.CANVAS)
    }
    fun canvas(document:InfiniteDocument) {
        if(requiredKind!=null && requiredKind!=DocumentKind.CANVAS) throw NativeReferenceFailure(NativeReferenceIssue.UNSUPPORTED)
        if(pageId!=null) throw NativeReferenceFailure(NativeReferenceIssue.UNSUPPORTED)
        if(document.identity.documentId!=documentId) throw NativeReferenceFailure(NativeReferenceIssue.CHANGED)
    }
    fun page(document:Document):com.xnotes.core.model.Page? {
        if(requiredKind!=null && requiredKind!=DocumentKind.NOTE) throw NativeReferenceFailure(NativeReferenceIssue.UNSUPPORTED)
        if(document.identity.documentId!=documentId) throw NativeReferenceFailure(NativeReferenceIssue.CHANGED)
        try {
            if(!document.hasReferenceAnchors && document.pages.any {it.referenceIdentity.id!=null}) throw IllegalArgumentException()
            com.xnotes.core.model.ReferenceAnchors.validateForWrite(document)
        } catch(error:RuntimeException) {
            throw NativeReferenceFailure(NativeReferenceIssue.UNAVAILABLE)
        }
        val id=pageId ?: return null
        if(!document.hasReferenceAnchors) throw NativeReferenceFailure(NativeReferenceIssue.UNAVAILABLE)
        val found=document.pages.filter {it.referenceIdentity.id==id}
        if(found.size>1) throw NativeReferenceFailure(NativeReferenceIssue.UNAVAILABLE)
        return found.singleOrNull() ?: throw NativeReferenceFailure(NativeReferenceIssue.DELETED)
    }
}
enum class NativeReferenceIssue { DELETED,UNAVAILABLE,DUPLICATE,BUSY,CHANGED,UNSUPPORTED }
class NativeReferenceFailure(val issue:NativeReferenceIssue):IllegalStateException()
