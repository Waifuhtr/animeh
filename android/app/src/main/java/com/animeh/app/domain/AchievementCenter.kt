package com.animeh.app.domain

import com.animeh.app.data.prefs.SettingsStore
import com.animeh.app.data.remote.dto.UserStatsDto
import com.animeh.app.data.repository.AuthRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import android.os.SystemClock
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Notices badges the moment they are earned, and queues the card for them.
 *
 * Badges are worked out from the profile's numbers (see [Badges]); this
 * remembers which ones each account has already been shown, so the card
 * appears once per badge. The first time it runs for an account it only
 * remembers — someone updating the app with forty episodes behind them should
 * not be greeted by six cards in a row.
 */
@Singleton
class AchievementCenter @Inject constructor(
    private val settingsStore: SettingsStore,
    private val auth: Provider<AuthRepository>,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _pending = MutableStateFlow<List<AchievementUnlock>>(emptyList())

    /** Cards waiting to be shown, oldest first. */
    val pending: StateFlow<List<AchievementUnlock>> = _pending.asStateFlow()

    private var lastRefresh = 0L

    /** Called with every fresh copy of the profile's numbers. */
    fun onStats(userId: Long, stats: UserStatsDto) {
        if (userId <= 0) return

        scope.launch {
            val badges = Badges.from(stats)
            val earned = badges.filter { it.earned }.map { it.id }.toSet()
            val seen = settingsStore.seenBadges(userId).first()

            if (seen == null) {
                settingsStore.setSeenBadges(userId, earned)
                return@launch
            }

            val fresh = badges.filter { it.earned && it.id !in seen }
            if (fresh.isEmpty()) return@launch

            settingsStore.setSeenBadges(userId, seen + fresh.map { it.id })
            _pending.update { queue ->
                queue + fresh.map { AchievementUnlock(it, earned.size, badges.size) }
            }
        }
    }

    /**
     * Something was just finished — an episode, a chapter. The profile is
     * asked for again (at most twice a minute) so a badge it earned shows up
     * now rather than the next time somebody opens their profile.
     */
    fun somethingFinished() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastRefresh < 30_000L) return
        lastRefresh = now

        scope.launch {
            val repository = auth.get()
            if (repository.isSignedIn) repository.refreshProfile()
        }
    }

    /** The front card was closed. */
    fun dismiss() {
        _pending.update { it.drop(1) }
    }
}

/** One card: the badge, and where the account stands after it. */
data class AchievementUnlock(val badge: Badge, val earned: Int, val total: Int)
