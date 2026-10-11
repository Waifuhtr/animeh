package com.animeh.app.domain

import com.animeh.app.BuildConfig
import com.animeh.app.core.ClientLog
import com.animeh.app.data.prefs.SettingsStore
import com.animeh.app.data.remote.dto.AppUpdateDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Whether this app is too old to use, and the thank-you after updating.
 *
 * The operator writes the newest version and an APK link in the plugin;
 * every app older than that gets a screen it cannot get past. The last
 * answer is kept on the phone, so an app opened offline is still held — and
 * a phone that updated is thanked once, on the first launch of the new
 * version.
 */
@Singleton
class UpdateGate @Inject constructor(
    private val settingsStore: SettingsStore,
) {
    /** This build's version, without the "-debug" suffix. */
    val current: String = AppVersion.clean(BuildConfig.VERSION_NAME)

    private val _required = MutableStateFlow<AppUpdateDto?>(null)

    /** The update this app must install before going on; null when it is current. */
    val required: StateFlow<AppUpdateDto?> = _required.asStateFlow()

    private val _thanks = MutableStateFlow<AppUpdateDto?>(null)

    /** Shown once after updating: the version now running and what is new in it. */
    val thanks: StateFlow<AppUpdateDto?> = _thanks.asStateFlow()

    private val json = Json { ignoreUnknownKeys = true }

    /** At launch, before the server has answered. */
    suspend fun restore() {
        val pending = settingsStore.pendingUpdate.first()?.let { runCatching { json.decodeFromString<AppUpdateDto>(it) }.getOrNull() }
        val last = settingsStore.lastVersion.first()

        // Updated since the last launch: say thank you, once.
        if (last != null && AppVersion.isNewer(current, last)) {
            _thanks.value = AppUpdateDto(
                latestVersion = current,
                notes = pending?.takeIf { AppVersion.compare(it.latestVersion, current) == 0 }?.notes.orEmpty(),
            )
            ClientLog.record("Uygulama güncellendi", "$last → $current")
        }
        if (last != current) settingsStore.setLastVersion(current)

        if (pending != null && pending.isUsable && AppVersion.isNewer(pending.latestVersion, current)) {
            _required.value = pending
        } else if (pending != null) {
            settingsStore.setPendingUpdate(null)
        }
    }

    /** With every answer from the server's config. */
    suspend fun configure(update: AppUpdateDto) {
        if (update.isUsable && AppVersion.isNewer(update.latestVersion, current)) {
            if (_required.value != update) ClientLog.record("Güncelleme gerekiyor", "$current → ${update.latestVersion}")
            _required.value = update
            settingsStore.setPendingUpdate(json.encodeToString(update))
        } else {
            // Current, or the operator turned it off: let the app through.
            _required.value = null
            // Kept when it describes this very version, for the thank-you notes.
            if (!update.isUsable || AppVersion.compare(update.latestVersion, current) != 0) {
                settingsStore.setPendingUpdate(null)
            } else {
                settingsStore.setPendingUpdate(json.encodeToString(update))
            }
        }
    }

    fun thanksShown() {
        _thanks.value = null
    }
}
