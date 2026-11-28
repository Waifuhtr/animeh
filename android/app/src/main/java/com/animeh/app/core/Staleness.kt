package com.animeh.app.core

/**
 * When a screen's data is worth fetching again.
 *
 * Stale when something it shows has changed (see [DataChanges]), or when it
 * is simply old: another phone, the web panel or another viewer can change
 * the catalogue without this app hearing about it, and a home screen that is
 * an hour old is wrong even if nothing here said so.
 *
 * @param maxAgeMillis How old the data may get before it is fetched again anyway.
 * @param clock Injected for tests.
 */
class Staleness(
    private val maxAgeMillis: Long,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var loadedAt = 0L
    private var dirty = false

    /** The data was just fetched. */
    fun loaded() {
        loadedAt = clock()
        dirty = false
    }

    /** Something it shows changed. */
    fun invalidate() {
        dirty = true
    }

    val isStale: Boolean
        get() = dirty || loadedAt == 0L || clock() - loadedAt >= maxAgeMillis
}
