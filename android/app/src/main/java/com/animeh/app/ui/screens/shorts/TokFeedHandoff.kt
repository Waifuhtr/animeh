package com.animeh.app.ui.screens.shorts

import com.animeh.app.data.remote.dto.ShortDto

/**
 * Carries a grid's videos to the feed that plays them.
 *
 * A navigation argument cannot hold a list of videos, and fetching them again
 * by id would be one request per video on a server with one core. The grid
 * puts what it already has here, the list route takes it once. After process
 * death the list is gone and the route shows the "not found" screen, which is
 * the honest answer.
 */
object TokFeedHandoff {
    data class Handed(val items: List<ShortDto>, val start: Int)

    @Volatile
    private var pending: Handed? = null

    fun put(items: List<ShortDto>, start: Int) {
        pending = Handed(items, start.coerceIn(0, (items.size - 1).coerceAtLeast(0)))
    }

    fun take(): Handed? = pending.also { pending = null }
}
