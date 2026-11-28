package com.animeh.app.core

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * "Something a screen is showing has changed" — said once, heard everywhere.
 *
 * Every list in the app used to be loaded when its view model was created and
 * never again. Home is the start destination, so its view model lives as long
 * as the process: a newly added anime, or the episode just watched in
 * "continue watching", only appeared after the app was killed and reopened.
 *
 * Screens now listen here and mark themselves stale; they reload the next
 * time they are on screen (see [com.animeh.app.ui.components.OnResumed]).
 * Marking rather than reloading on the spot matters for [PROGRESS]: the player
 * reports a position every few seconds, and a home screen nobody can see must
 * not fetch itself every few seconds behind it.
 */
object DataChanges {

    enum class Kind {
        /** A work, episode or chapter was added, edited or removed. */
        CATALOG,

        /** Watch or read progress moved. */
        PROGRESS,

        /** Favourites, lists, ratings — the account's own shelves. */
        LIBRARY,
    }

    private val _events = MutableSharedFlow<Kind>(
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    val events: SharedFlow<Kind> = _events.asSharedFlow()

    fun notify(kind: Kind) {
        _events.tryEmit(kind)
    }

    /**
     * Which change a successful write to [path] stands for, if any.
     *
     * Pure so it can be tested; the interceptor in the network module calls
     * it for every non-GET request that succeeded.
     */
    fun kindFor(method: String, path: String): Kind? {
        if (method.equals("GET", ignoreCase = true) || method.equals("HEAD", ignoreCase = true)) return null

        return when {
            path.contains("/me/history") || path.contains("/progress") -> Kind.PROGRESS
            path.contains("/admin/") || path.contains("/storage/") || path.contains("/manga/import") -> Kind.CATALOG
            path.contains("/me/") || path.contains("/reviews") || path.contains("/ratings") -> Kind.LIBRARY
            else -> null
        }
    }
}
