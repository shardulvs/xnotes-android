package com.xnotes.ui

import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.CopyOnWriteArrayList

internal class RetiredEditors {

    private val jobs = CopyOnWriteArrayList<CompletableJob>()

    fun add(job: CompletableJob) {
        jobs.removeAll { it.isCompleted }
        jobs += job
    }

    suspend fun await(capMs: Long = CAP_MS) {
        jobs.removeAll { it.isCompleted }
        if (jobs.isEmpty()) return
        jobs.forEach { it.complete() }
        withTimeoutOrNull(capMs) { jobs.forEach { it.join() } }
        jobs.removeAll { it.isCompleted }
    }

    companion object {
        val inProcess = RetiredEditors()

        private const val CAP_MS = 30_000L
    }
}
