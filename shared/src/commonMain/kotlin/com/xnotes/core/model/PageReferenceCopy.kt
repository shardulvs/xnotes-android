package com.xnotes.core.model

import com.xnotes.core.util.identityMap
import com.xnotes.format.withDocumentId
import kotlin.uuid.Uuid
import okio.Buffer

class PageReferenceScope private constructor(
    val documentId:String,
    val parent:PageReferenceScope?,
    private val depth:Int,
) {
    fun child(documentId:String):PageReferenceScope {
        ReferenceIdentity.requireUuid(documentId)
        var cursor:PageReferenceScope?=this
        while(cursor!=null) {
            require(cursor.documentId!=documentId) {"Copy target is already in this lineage"}
            cursor=cursor.parent
        }
        require(depth<MAX_DEPTH) {"Page copy lineage limit exceeded"}
        return PageReferenceScope(documentId,this,depth+1)
    }

    fun contains(scope:PageReferenceScope):Boolean {
        var cursor:PageReferenceScope?=this
        while(cursor!=null) {if(cursor===scope) return true;cursor=cursor.parent}
        return false
    }

    fun translate(id:String,from:PageReferenceScope):String {
        ReferenceIdentity.requireUuid(id)
        val steps=ArrayList<PageReferenceScope>()
        var cursor:PageReferenceScope?=this
        while(cursor!==from) {
            require(cursor!=null) {"Page belongs to another copy lineage"}
            steps.add(cursor);cursor=cursor.parent
        }
        var result=id
        for(step in steps.asReversed()) {
            result=uuidV5(Uuid.parse(step.documentId),"xnotes-page-copy-v1:${step.parent!!.documentId}:$result")
        }
        return result
    }

    companion object {
        // Bounds both runtime work and the lineage descriptor that session persistence will carry.
        private const val MAX_DEPTH=1024
        fun root(documentId:String):PageReferenceScope {
            ReferenceIdentity.requireUuid(documentId)
            return PageReferenceScope(documentId,null,0)
        }
        internal fun uuidV5(namespace:Uuid,name:String):String {
            val bytes=Buffer().write(namespace.toByteArray()).writeUtf8(name).sha1().toByteArray()
            bytes[6]=((bytes[6].toInt() and 0x0f) or 0x50).toByte()
            bytes[8]=((bytes[8].toInt() and 0x3f) or 0x80).toByte()
            return Uuid.fromByteArray(bytes.copyOf(16)).toString()
        }
    }
}

internal data class PageReferenceBinding(val identity:ReferenceIdentity,val scope:PageReferenceScope?)

private data class ReferenceUpdate(val page:Page,val binding:PageReferenceBinding,val initialId:String?) {
    fun apply() {
        initialId?.let(binding.identity::restore)
        page.referenceBinding=binding
    }
}

private fun referenceUpdates(
    pages:List<Page>,
    target:PageReferenceScope,
    allowMissing:Boolean,
    unscoped:PageReferenceScope?,
    sourceLimit:PageReferenceScope=target,
):List<ReferenceUpdate> {
    require(pages.isNotEmpty() && pages.size<=ReferenceAnchors.MAX_TARGETS) {"Invalid referenced page count"}
    val members=identityMap<Page,Boolean>()
    val containers=identityMap<ReferenceIdentity,Boolean>()
    val oldIds=hashSetOf<String>()
    val nextIds=hashSetOf<String>()
    val changes=ArrayList<ReferenceUpdate>(pages.size)
    for(page in pages) {
        require(members.put(page,true)==null) {"Duplicate page membership"}
        val before=page.referenceBinding
        require(containers.put(before.identity,true)==null) {"Duplicate page reference container"}
        val old=before.identity.id
        if(old!=null) {ReferenceIdentity.requireUuid(old);require(oldIds.add(old)) {"Duplicate page reference identity"}}
        val from=before.scope ?: if(old==null) target else requireNotNull(unscoped) {"Page identity has no copy provenance"}
        require(sourceLimit.contains(from) || (old==null && from===target)) {"Page belongs to another copy lineage"}
        val next=if(old==null) {
            require(allowMissing) {"Missing page reference identity"}
            com.xnotes.kio.Uuids.random()
        } else target.translate(old,from)
        require(nextIds.add(next)) {"Page reference collision"}
        val identity=if(old==null || old==next) before.identity else ReferenceIdentity().also {it.restore(next)}
        changes.add(ReferenceUpdate(page,PageReferenceBinding(identity,target),if(old==null) next else null))
    }
    // A copy must not reuse another page's original ID, even across different source scopes.
    for(change in changes) {
        val old=change.page.referenceIdentity.id
        val next=change.initialId ?: change.binding.identity.id!!
        require(next==old || next !in oldIds) {"Copied page identity overlaps its source"}
    }
    return changes
}

fun Document.bindLoadedReferenceScope() {
    check(hasReferenceAnchors)
    val scope=PageReferenceScope.root(identity.documentId)
    val updates=referenceUpdates(pages,scope,false,scope)
    updates.forEach {it.apply()}
    pageReferenceScope=scope
}

internal fun Document.prepareScopedReferenceAnchors(scope:PageReferenceScope=pageReferenceScope ?: PageReferenceScope.root(identity.documentId)) {
    if(scope.parent!=null) check(identity.documentId==scope.documentId) {"Document identity differs from its copy scope"}
    val updates=referenceUpdates(pages,scope,true,if(scope.parent==null) scope else null)
    updates.forEach {it.apply()}
    pageReferenceScope=scope
}

class PageReferenceCopy private constructor(
    private val owner:Document,
    private val source:PageReferenceScope,
    private val sourceIdentity:com.xnotes.format.BundleIdentity,
    private val anchored:Boolean,
    val scope:PageReferenceScope,
) {
    private val ownerToken=owner.snapshotOwnerToken

    fun project(snapshot:Document):Document {
        require(snapshot.isWriteSnapshot && snapshot.snapshotOwnerToken===ownerToken) {"Copy requires this owner's writer snapshot"}
        require(snapshot.hasReferenceAnchors==anchored) {"Reference mode changed during copy"}
        val from=requireNotNull(snapshot.pageReferenceScope) {"Snapshot has no copy scope"}
        require(snapshot.identity.documentId==from.documentId && scope.contains(from)) {"Snapshot belongs to another copy scope"}
        if(anchored) require(snapshot.pages.all {it.referenceBinding.scope===from}) {"Snapshot contains pages outside its frozen scope"}
        val projected=snapshot.copyWriteSnapshot()
        if(anchored) {
            val updates=referenceUpdates(projected.pages,scope,false,null)
            updates.forEach {it.apply()}
        }
        projected.identity=snapshot.identity.withDocumentId(scope.documentId)
        projected.pageReferenceScope=scope
        return projected
    }

    fun adopt(document:Document) {
        require(document===owner && !document.isWriteSnapshot) {"Copy adoption requires the original owner"}
        if(document.pageReferenceScope===scope && document.identity==sourceIdentity.withDocumentId(scope.documentId)) {
            require(document.hasReferenceAnchors==anchored) {"Reference mode changed during copy"}
            if(anchored) document.prepareScopedReferenceAnchors()
            return
        }
        require(document.identity==sourceIdentity && document.pageReferenceScope===source && document.hasReferenceAnchors==anchored) {"Copy context is stale"}
        val updates=if(anchored) referenceUpdates(document.pages,scope,true,null,source) else emptyList()
        updates.forEach {it.apply()}
        document.identity=sourceIdentity.withDocumentId(scope.documentId)
        document.pageReferenceScope=scope
    }

    companion object {
        fun prepare(document:Document,targetDocumentId:String=com.xnotes.kio.Uuids.random()):PageReferenceCopy {
            require(!document.isWriteSnapshot) {"Copy context must be prepared by the model owner"}
            // Validate the target and the established scope before preparing any new page IDs.
            val source=document.pageReferenceScope ?: PageReferenceScope.root(document.identity.documentId)
            require(source.documentId==document.identity.documentId) {"Document identity differs from its copy scope"}
            val target=source.child(targetDocumentId)
            if(document.hasReferenceAnchors) document.prepareScopedReferenceAnchors(source)
            document.pageReferenceScope=source
            return PageReferenceCopy(document,source,document.identity,document.hasReferenceAnchors,target)
        }
    }
}
