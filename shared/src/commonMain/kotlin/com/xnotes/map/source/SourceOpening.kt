package com.xnotes.map.source

import com.xnotes.map.SourceRef

enum class PageIdEnableResult {
    ENABLED,

    CHANGED,

    FAILED,

    RETAINED,
}

sealed interface FollowResult {
    data object Opened : FollowResult

    data object Cancelled : FollowResult

    data class Failed(val status: SourceStatus?) : FollowResult
}

enum class BackResult {
    BACK,

    CANVAS_GONE,

    STAYED,
}

interface MapSourceOpener {
    val trip: SourceTrip
    val busy: Boolean
    suspend fun follow(ref: SourceRef, from: MapReturn): FollowResult
    suspend fun back(): BackResult
}
