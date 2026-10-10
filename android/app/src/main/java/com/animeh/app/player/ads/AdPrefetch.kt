package com.animeh.app.player.ads

/**
 * When to ask the network for the next ad, and what to do when it has none.
 *
 * The first version asked at the moment of the break: the episode paused,
 * the request went out, and when the answer was an empty `<VAST/>` — which
 * the network sends whenever it has already shown this viewer an ad inside
 * its frequency window — the viewer watched a "loading" overlay for a few
 * seconds and the episode carried on. The break was marked as played anyway,
 * so nothing was tried again until the next interval, which hit the same
 * window. On the phone that read as "an ad once per launch, then just a
 * stutter every four minutes".
 *
 * Now the ad is fetched [LEAD_MS] ahead, the episode pauses only for an ad
 * that is already in hand, and an empty answer is retried a little later
 * rather than spending the break. Pure arithmetic, so the rules are tested
 * without a player.
 */
object AdPrefetch {

    /** How far ahead of a break the ad is asked for. */
    const val LEAD_MS = 30_000L

    /**
     * How long to wait after an empty answer before asking again.
     *
     * Wall time, not playback position: a viewer who seeks backwards must not
     * push the retry out of reach, and the network's window runs on the
     * clock, not on the episode.
     */
    const val RETRY_GAP_MS = 45_000L

    /** Empty answers tolerated for one break before it is given up. */
    const val MAX_ATTEMPTS = 3

    /**
     * The break worth preparing for now, or -1 for none.
     *
     * The next one that has not been played, once the position is within
     * [LEAD_MS] of it — and not one that would land in the closing credits,
     * where [AdSchedule.isDue] would refuse to show it anyway.
     */
    fun upcoming(
        positionMs: Long,
        durationMs: Long,
        intervalMs: Long,
        preroll: Boolean,
        lastPlayed: Int,
    ): Int {
        if (intervalMs <= 0 || positionMs < 0) return -1

        val index = AdSchedule.indexAt(positionMs + LEAD_MS, intervalMs, preroll)
        if (index <= lastPlayed) return -1

        if (durationMs > 0) {
            val at = AdSchedule.positionOf(index, intervalMs, preroll)
            if (durationMs - at <= AdSchedule.TAIL_MS) return -1
        }

        return index
    }

    /**
     * After an empty answer: when to try again, or null to give the break up.
     *
     * @param attempts empty answers so far for this break, including this one.
     */
    fun retryAt(nowMs: Long, attempts: Int): Long? =
        if (attempts >= MAX_ATTEMPTS) null else nowMs + RETRY_GAP_MS
}
