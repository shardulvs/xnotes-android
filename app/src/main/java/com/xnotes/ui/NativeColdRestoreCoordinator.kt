package com.xnotes.ui

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

internal class NativeColdRestoreCoordinator(private val host:Host) {
    interface Host {
        fun ensurePanes(slots:List<ColdNativeSlot>)
        fun captureInitialProof():()->Boolean
        fun captureAdoptionProof():()->Boolean
        suspend fun prepareNote(slot:ColdNativeSlot.Note):Participant?
        suspend fun prepareCanvas(slot:ColdNativeSlot.Canvas):Participant?
        fun attachShared(slot:ColdNativeSlot.Shared)
        fun applyLayout(layout:ColdNativeLayout)
    }

    interface Participant {
        suspend fun verify():Boolean
        fun claim():Boolean
        fun apply()
        suspend fun close()
    }

    suspend fun prepare(value:LastPresentation.Native,stillCurrent:()->Boolean):PreparedColdNativePresentation? {
        // The persisted contract, checked before any pane is allocated or private cache is read.
        if(!stillCurrent() || !PresentationValidation.accepts(value)) return null
        host.ensurePanes(value.slots)
        val initial=host.captureInitialProof()
        val participants=ArrayList<Participant>()
        var handedOff=false
        var failure:Throwable?=null
        try {
            if(!stillCurrent() || !initial()) return null
            for(slot in value.slots) {
                participants+=when(slot) {
                    is ColdNativeSlot.Note->host.prepareNote(slot) ?: return null
                    is ColdNativeSlot.Canvas->host.prepareCanvas(slot) ?: return null
                    else->continue // Home and borrowed views never read a private cache.
                }
                // Preparing is read-only but advances the slot's adoption request, so rebind below.
                if(!stillCurrent()) return null
            }
            val adoption=host.captureAdoptionProof()
            val cap=PreparedColdNativePresentation(participants,value,{stillCurrent() && adoption()},host)
            handedOff=true;return cap
        } catch(error:Throwable) {
            failure=error;throw error
        } finally {if(!handedOff) closeAll(participants,failure)}
    }
}

internal class PreparedColdNativePresentation internal constructor(
    private val participants:List<NativeColdRestoreCoordinator.Participant>,
    private val value:LastPresentation.Native,
    private val current:()->Boolean,
    private val host:NativeColdRestoreCoordinator.Host,
) {
    private var claimed=false
    private var adopted=false
    private var closed=false
    private var verified = false
    suspend fun verify(): Boolean {
        verified = !closed && !claimed && current() && participants.all { it.verify() } && current()
        return verified
    }
    fun claimForAdoption():Boolean {
        if(!verified || closed || claimed || !current() || !participants.all {it.claim()}) return false
        claimed=true;return true
    }
    fun applyAdoption() {
        check(!closed && claimed && !adopted);adopted=true
        // Every proof has been consumed before the first model or view changes.
        for(participant in participants) participant.apply()
        for(slot in value.slots.filterIsInstance<ColdNativeSlot.Shared>()) host.attachShared(slot)
        host.applyLayout(value.layout)
    }
    suspend fun close() {if(!closed) {closed=true;closeAll(participants)}}
}

private suspend fun closeAll(participants:List<NativeColdRestoreCoordinator.Participant>,original:Throwable?=null)=withContext(NonCancellable) {
    var failure=original
    for(participant in participants) {
        try {participant.close()} catch(error:Throwable) {
            val first=failure
            if(first==null) failure=error else if(first!==error) first.addSuppressed(error)
        }
    }
    // Release every candidate, but never replace the error that caused preparation to unwind.
    if(original==null) failure?.let {throw it}
    Unit
}
