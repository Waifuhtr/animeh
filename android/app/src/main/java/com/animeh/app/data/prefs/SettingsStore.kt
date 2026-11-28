package com.animeh.app.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.animeh.app.BuildConfig
import com.animeh.app.data.remote.dto.AppSettingsDto
import com.animeh.app.ui.screens.shorts.feed.TokPlaybackPrefs
import com.animeh.app.ui.screens.shorts.feed.sanitizeSpeed
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "animeh_settings")

/**
 * Preferences that must work signed out and offline.
 *
 * The server also stores these (so they follow the user to a new device), but
 * the player reads them on every launch and cannot wait for a network call to
 * know whether subtitles are on. So DataStore is the source of truth for
 * reading, and the server copy is a sync target.
 *
 * [apiBase] is here rather than in BuildConfig alone because §5.4 of the
 * migration design has the backend moving hosts: the user must be able to
 * point the app at a new WordPress without a new APK.
 */
@Singleton
class SettingsStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    val settings: Flow<LocalSettings> = context.dataStore.data.map { prefs ->
        LocalSettings(
            defaultQuality = prefs[KEY_QUALITY] ?: "auto",
            subtitleLanguage = prefs[KEY_SUBTITLE_LANG] ?: "tr",
            subtitlesEnabled = prefs[KEY_SUBTITLES_ON] ?: true,
            autoplayNext = prefs[KEY_AUTOPLAY] ?: true,
            skipIntro = prefs[KEY_SKIP_INTRO] ?: true,
            dataSaver = prefs[KEY_DATA_SAVER] ?: false,
            wifiOnlyDownload = prefs[KEY_WIFI_ONLY] ?: true,
            notifications = prefs[KEY_NOTIFICATIONS] ?: true,
            playbackSpeed = prefs[KEY_SPEED] ?: 1.0f,
            subtitleScale = prefs[KEY_SUBTITLE_SCALE] ?: 1.0f,
            spatialAudio = prefs[KEY_SPATIAL_ON] ?: false,
            spatialStrength = prefs[KEY_SPATIAL_STRENGTH] ?: 0.6f,
            rotaryAudio = prefs[KEY_ROTARY_ON] ?: false,
            rotarySpeed = prefs[KEY_ROTARY_SPEED] ?: 0.16f,
            accent = prefs[KEY_ACCENT] ?: "",
        )
    }

    /**
     * The accent on its own, for the theme.
     *
     * Separate from [settings] so the composition that draws every screen is
     * not recomposed by a subtitle slider. The whole app hangs off this one,
     * and it should change when the colour changes and at no other time.
     */
    val accent: Flow<String> = context.dataStore.data
        .map { prefs -> prefs[KEY_ACCENT] ?: "" }
        .distinctUntilChanged()

    val apiBase: Flow<String> = context.dataStore.data.map { prefs ->
        normaliseBase(prefs[KEY_API_BASE] ?: BuildConfig.DEFAULT_API_BASE)
    }

    /**
     * The address read synchronously, for the OkHttp interceptor.
     *
     * Blocking on DataStore inside an interceptor would deadlock the
     * dispatcher, so the current value is mirrored here whenever it changes.
     */
    @Volatile
    var currentApiBase: String = normaliseBase(BuildConfig.DEFAULT_API_BASE)
        private set

    suspend fun setApiBase(value: String) {
        val normalised = normaliseBase(value)
        context.dataStore.edit { it[KEY_API_BASE] = normalised }
        currentApiBase = normalised
    }

    /**
     * The stored address, read once and mirrored into [currentApiBase].
     *
     * [primeApiBase] keeps collecting for the life of the process and so never
     * returns; anything that has to know the address is right *before* it makes
     * a request needs this instead.
     */
    suspend fun awaitApiBase(): String {
        val stored = context.dataStore.data.first()[KEY_API_BASE]
        val value = normaliseBase(stored ?: BuildConfig.DEFAULT_API_BASE)
        currentApiBase = value

        return value
    }

    /** Called once at startup so [currentApiBase] is right before any request. */
    suspend fun primeApiBase() {
        val stored = context.dataStore.data.map { it[KEY_API_BASE] }
        stored.collect { value ->
            currentApiBase = normaliseBase(value ?: BuildConfig.DEFAULT_API_BASE)
        }
    }

    /** Pure black grounds, for OLED screens. */
    val amoled: Flow<Boolean> = context.dataStore.data.map { it[KEY_AMOLED] == true }

    suspend fun setAmoled(value: Boolean) = edit { it[KEY_AMOLED] = value }

    /** Badges an account has already been shown the card for; null before the first look. */
    fun seenBadges(userId: Long): Flow<Set<String>?> = context.dataStore.data.map { prefs ->
        prefs[stringSetPreferencesKey("badges_seen_$userId")]
    }

    suspend fun setSeenBadges(userId: Long, ids: Set<String>) =
        edit { it[stringSetPreferencesKey("badges_seen_$userId")] = ids }

    /** The required update last heard of, as JSON; null when none. */
    val pendingUpdate: Flow<String?> = context.dataStore.data.map { it[KEY_PENDING_UPDATE] }

    suspend fun setPendingUpdate(value: String?) = edit {
        if (value == null) it.remove(KEY_PENDING_UPDATE) else it[KEY_PENDING_UPDATE] = value
    }

    /** The version that ran last time; null on the very first launch. */
    val lastVersion: Flow<String?> = context.dataStore.data.map { it[KEY_LAST_VERSION] }

    suspend fun setLastVersion(value: String) = edit { it[KEY_LAST_VERSION] = value }

    /** Whether the one-page introduction has been seen. */
    val introSeen: Flow<Boolean> = context.dataStore.data.map { it[KEY_INTRO_SEEN] == true }

    suspend fun setIntroSeen(seen: Boolean = true) = edit { it[KEY_INTRO_SEEN] = seen }

    /** Series this viewer has already accepted the adult warning for. */
    val acknowledgedAdult: Flow<Set<Long>> = context.dataStore.data.map { prefs ->
        prefs[KEY_ADULT_OK].orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
    }

    /**
     * Remember that this series was accepted.
     *
     * Stored as a string set because DataStore Preferences has no long-set
     * type; the ids are round-tripped through their decimal form.
     */
    suspend fun acknowledgeAdult(workId: Long) {
        context.dataStore.edit { prefs ->
            prefs[KEY_ADULT_OK] = prefs[KEY_ADULT_OK].orEmpty() + workId.toString()
        }
    }

    /**
     * The name the sign-in form last filled itself with, if it was asked to.
     *
     * "Beni hatırla" cannot mean "keep me signed in" here — the session is
     * already kept, on this device, until somebody signs out. What it is
     * actually asked for is not having to type the same name again, so that
     * is what it does. Blank means the box was unticked, and unticking it
     * also forgets what was stored.
     */
    val rememberedLogin: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_REMEMBERED_LOGIN].orEmpty()
    }

    suspend fun rememberLogin(value: String) = edit { it[KEY_REMEMBERED_LOGIN] = value.trim() }

    suspend fun setQuality(value: String) = edit { it[KEY_QUALITY] = value }
    suspend fun setSubtitleLanguage(value: String) = edit { it[KEY_SUBTITLE_LANG] = value }
    suspend fun setSubtitlesEnabled(value: Boolean) = edit { it[KEY_SUBTITLES_ON] = value }
    suspend fun setAutoplayNext(value: Boolean) = edit { it[KEY_AUTOPLAY] = value }
    suspend fun setSkipIntro(value: Boolean) = edit { it[KEY_SKIP_INTRO] = value }
    suspend fun setDataSaver(value: Boolean) = edit { it[KEY_DATA_SAVER] = value }
    suspend fun setWifiOnlyDownload(value: Boolean) = edit { it[KEY_WIFI_ONLY] = value }
    suspend fun setNotifications(value: Boolean) = edit { it[KEY_NOTIFICATIONS] = value }
    suspend fun setPlaybackSpeed(value: Float) = edit { it[KEY_SPEED] = value }
    suspend fun setSubtitleScale(value: Float) = edit { it[KEY_SUBTITLE_SCALE] = value }

    /** The palette slug; anything unrecognised falls back to the default. */
    suspend fun setAccent(slug: String) = edit { it[KEY_ACCENT] = slug }

    suspend fun setSpatialAudio(value: Boolean) = edit { it[KEY_SPATIAL_ON] = value }
    suspend fun setSpatialStrength(value: Float) = edit { it[KEY_SPATIAL_STRENGTH] = value }
    suspend fun setRotaryAudio(value: Boolean) = edit { it[KEY_ROTARY_ON] = value }
    suspend fun setRotarySpeed(value: Float) = edit { it[KEY_ROTARY_SPEED] = value }

    /** Overwrite local preferences with what the server has. */
    suspend fun applyRemote(remote: AppSettingsDto) = edit { prefs ->
        prefs[KEY_QUALITY] = remote.defaultQuality
        prefs[KEY_SUBTITLE_LANG] = remote.subtitleLanguage
        prefs[KEY_SUBTITLES_ON] = remote.subtitlesEnabled
        prefs[KEY_AUTOPLAY] = remote.autoplayNext
        prefs[KEY_SKIP_INTRO] = remote.skipIntro
        prefs[KEY_DATA_SAVER] = remote.dataSaver
        prefs[KEY_WIFI_ONLY] = remote.wifiOnlyDownload
        prefs[KEY_NOTIFICATIONS] = remote.notifications
    }

    private suspend fun edit(block: (MutablePreferences) -> Unit) {
        context.dataStore.edit(block)
    }

    private fun normaliseBase(value: String): String {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return BuildConfig.DEFAULT_API_BASE

        // Retrofit requires a trailing slash on a base URL and throws at
        // construction without one — a crash on launch rather than a bad
        // request, so it is fixed here instead of validated.
        var base = if (trimmed.endsWith("/")) trimmed else "$trimmed/"

        // Accept what someone would actually paste: the site root, or the REST
        // root, and complete it to this plugin's namespace.
        if (!base.contains("/wp-json/")) {
            base += "wp-json/animeh/v1/"
        } else if (base.endsWith("/wp-json/")) {
            base += "animeh/v1/"
        }

        return base
    }

    private companion object {
        val KEY_API_BASE = stringPreferencesKey("api_base")
        val KEY_QUALITY = stringPreferencesKey("default_quality")
        val KEY_SUBTITLE_LANG = stringPreferencesKey("subtitle_language")
        val KEY_SUBTITLES_ON = booleanPreferencesKey("subtitles_enabled")
        val KEY_AUTOPLAY = booleanPreferencesKey("autoplay_next")
        val KEY_SKIP_INTRO = booleanPreferencesKey("skip_intro")
        val KEY_DATA_SAVER = booleanPreferencesKey("data_saver")
        val KEY_WIFI_ONLY = booleanPreferencesKey("wifi_only_download")
        val KEY_NOTIFICATIONS = booleanPreferencesKey("notifications")
        val KEY_INTRO_SEEN = booleanPreferencesKey("intro_seen")
        val KEY_AMOLED = booleanPreferencesKey("amoled")
        val KEY_PENDING_UPDATE = stringPreferencesKey("pending_update")
        val KEY_LAST_VERSION = stringPreferencesKey("last_version")

        /**
         * Which flagged series this viewer has already said yes to.
         *
         * Persisted rather than per-session: the ask is meant to be once per
         * anime, and a warning that comes back every time the app restarts is
         * a warning people learn to tap through without reading.
         */
        val KEY_ADULT_OK = stringSetPreferencesKey("adult_acknowledged")
        val KEY_SPEED = floatPreferencesKey("playback_speed")

        /**
         * A multiplier on whatever size the subtitle script asks for.
         *
         * One means exactly what the typesetter wrote, which is the only
         * honest default. It is a setting because that number is not always
         * sensible on a phone: a script authored at 1080p may ask for a
         * seventy-pixel line, which is right on a television and enormous six
         * inches from your face, and nothing in the file distinguishes the
         * two.
         */
        val KEY_SUBTITLE_SCALE = floatPreferencesKey("subtitle_scale")

        /** What the sign-in field pre-fills with; blank when not remembered. */
        val KEY_REMEMBERED_LOGIN = stringPreferencesKey("remembered_login")

        /**
         * The two sound effects, and both of them off.
         *
         * Neither is a correction to how an episode sounds — they are effects
         * somebody may want, on headphones, some of the time. Anything that
         * changes what a mix sounds like without being asked is a bug, so the
         * default is the mix as it was made.
         */
        val KEY_SPATIAL_ON = booleanPreferencesKey("spatial_audio")
        val KEY_SPATIAL_STRENGTH = floatPreferencesKey("spatial_strength")
        val KEY_ROTARY_ON = booleanPreferencesKey("rotary_audio")
        val KEY_ROTARY_SPEED = floatPreferencesKey("rotary_speed")
        val KEY_ACCENT = stringPreferencesKey("app_accent")

        // AnimehTok (plan A3, A6, C3).
        val KEY_TOK_SPEED = floatPreferencesKey("tok_speed")
        val KEY_TOK_AUTO_SCROLL = booleanPreferencesKey("tok_auto_scroll")
        val KEY_TOK_DATA_SAVER = booleanPreferencesKey("tok_data_saver")
        /** Son aramalar, en yenisi başta; satır sonuyla ayrılmış (sorgular tek satırdır). */
        val KEY_TOK_SEARCH_HISTORY = stringPreferencesKey("tok_search_history")
        val KEY_TOK_DAILY_LIMIT = intPreferencesKey("tok_daily_limit_min")
        val KEY_TOK_BREAK_EVERY = intPreferencesKey("tok_break_every_min")
        val KEY_TOK_LIMIT_PIN = stringPreferencesKey("tok_limit_pin_hash")

        /** Günlük izleme dakikası: `tok_minutes_yyyy-MM-dd`. */
        fun tokMinutesKey(day: String) = intPreferencesKey("tok_minutes_$day")
    }

    // ---- AnimehTok ----

    /** Tok oynatma tercihleri; bozuk hız 1x'e düşer. */
    val tokPlayback: Flow<TokPlaybackPrefs> = context.dataStore.data
        .map { prefs ->
            TokPlaybackPrefs(
                speed = sanitizeSpeed(prefs[KEY_TOK_SPEED] ?: 1f),
                autoScroll = prefs[KEY_TOK_AUTO_SCROLL] ?: false,
                dataSaver = prefs[KEY_TOK_DATA_SAVER] ?: false,
            )
        }
        .distinctUntilChanged()

    suspend fun setTokSpeed(value: Float) = edit { it[KEY_TOK_SPEED] = sanitizeSpeed(value) }
    suspend fun setTokAutoScroll(value: Boolean) = edit { it[KEY_TOK_AUTO_SCROLL] = value }
    suspend fun setTokDataSaver(value: Boolean) = edit { it[KEY_TOK_DATA_SAVER] = value }

    /** Tok arama geçmişi (en yeni başta). Doğrudan değil, `TokSearchHistory` üzerinden kullanın. */
    val tokSearchHistory: Flow<List<String>> = context.dataStore.data
        .map { prefs ->
            prefs[KEY_TOK_SEARCH_HISTORY].orEmpty().split('\n').filter { it.isNotBlank() }
        }
        .distinctUntilChanged()

    suspend fun setTokSearchHistory(items: List<String>) = edit { prefs ->
        val clean = items.map { it.replace('\n', ' ').trim() }.filter { it.isNotEmpty() }
        if (clean.isEmpty()) prefs.remove(KEY_TOK_SEARCH_HISTORY)
        else prefs[KEY_TOK_SEARCH_HISTORY] = clean.joinToString("\n")
    }

    /** Günlük ekran süresi sınırı (dakika); 0 = kapalı. */
    val tokDailyLimitMin: Flow<Int> = context.dataStore.data.map { it[KEY_TOK_DAILY_LIMIT] ?: 0 }
    suspend fun setTokDailyLimitMin(value: Int) = edit { it[KEY_TOK_DAILY_LIMIT] = value.coerceAtLeast(0) }

    /** Mola hatırlatıcısı aralığı (dakika); 0 = kapalı. */
    val tokBreakEveryMin: Flow<Int> = context.dataStore.data.map { it[KEY_TOK_BREAK_EVERY] ?: 0 }
    suspend fun setTokBreakEveryMin(value: Int) = edit { it[KEY_TOK_BREAK_EVERY] = value.coerceAtLeast(0) }

    /** Sınırı değiştirmek için istenen PIN'in özeti (`hashScreenTimePin`); boş = PIN yok. */
    val tokLimitPinHash: Flow<String> = context.dataStore.data.map { it[KEY_TOK_LIMIT_PIN].orEmpty() }
    suspend fun setTokLimitPinHash(value: String) = edit { prefs ->
        if (value.isEmpty()) prefs.remove(KEY_TOK_LIMIT_PIN) else prefs[KEY_TOK_LIMIT_PIN] = value
    }

    /** O günün Tok dakikası; [day] `yyyy-MM-dd`. */
    suspend fun tokMinutes(day: String): Int = context.dataStore.data.first()[tokMinutesKey(day)] ?: 0

    /** O günün dakikasını yazar ve başka günlerin anahtarlarını temizler (yalnız bugün tutulur). */
    suspend fun setTokMinutes(day: String, minutes: Int) = edit { prefs ->
        val keep = tokMinutesKey(day)
        prefs.asMap().keys
            .filter { it.name.startsWith("tok_minutes_") && it.name != keep.name }
            .forEach { prefs.remove(it) }
        prefs[keep] = minutes.coerceAtLeast(0)
    }
}

data class LocalSettings(
    val defaultQuality: String = "auto",
    val subtitleLanguage: String = "tr",
    val subtitlesEnabled: Boolean = true,
    val autoplayNext: Boolean = true,
    val skipIntro: Boolean = true,
    val dataSaver: Boolean = false,
    val wifiOnlyDownload: Boolean = true,
    val notifications: Boolean = true,
    val playbackSpeed: Float = 1.0f,
    /** Multiplier on the size the subtitle script asks for; 1 is as written. */
    val subtitleScale: Float = 1.0f,
    /** Stereo widening through the device's own effect. Off by default. */
    val spatialAudio: Boolean = false,
    val spatialStrength: Float = 0.6f,
    /** The slow circling pan the internet calls 8D. Off by default. */
    val rotaryAudio: Boolean = false,
    /** Sweeps per second for the circling pan. */
    val rotarySpeed: Float = 0.16f,
    /**
     * The palette slug the app is dressed in.
     *
     * Empty means the default, which is the purple the product was drawn in.
     * Stored as a slug rather than a colour so the design can adjust what
     * "Okyanus" means without every phone keeping an old hex value.
     */
    val accent: String = "",
)
