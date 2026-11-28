package com.animeh.app.ui.screens.shorts

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The feed's engine.
 *
 * Its own class rather than four lines inside the composable, because every
 * line in it is a measured decision about the one number that matters: how long
 * after a swipe the first frame appears. Built as `ExoPlayer.Builder(context)`
 * with nothing set, that number was ten to thirty seconds on a phone
 * connection. Four things caused it.
 *
 * **1. The default start threshold is 2.5 seconds of media.** ExoPlayer will
 * not show a frame until `bufferForPlaybackMs` is buffered, and the default is
 * 2500. A phone-recorded clip runs at 10–25 Mbps, so 2.5 seconds of it is three
 * to eight megabytes — twenty seconds of downloading before anything appears.
 * Here it is 250 ms. A short is fifteen seconds long and starts again by
 * itself; there is nothing to protect with a deep pre-roll, and a stall costs
 * less than never starting.
 *
 * **2. `REPEAT_MODE_ONE` switched off all preloading.** ExoPlayer buffers ahead
 * into the *next window of the timeline*, and under repeat-one the next window
 * is the current one — so it never touched the following video and every swipe
 * began from nothing. That was the reason the feed was slow on the second video
 * as well as the first, which is the part that made it feel broken rather than
 * merely slow. Repeat is off now and looping is done by seeking back to zero at
 * the end, which leaves the playlist free to buffer forward.
 *
 * **3. Nothing was kept.** Swiping back re-downloaded a video that had just
 * been watched. A small disk cache makes going back instant and makes a second
 * pass over the same feed free — but only once it is keyed on something that
 * stays still; see [PathCacheKeys].
 *
 * **4. A fresh connection per video.** The default data source opens its own
 * sockets; sharing the app's OkHttp client reuses the pool and the TLS session
 * that the feed request itself just established.
 */
/**
 * What the disk cache files a video under.
 *
 * The default is the whole URI, and a video's URI is a presigned link: it
 * carries the moment it was signed and a signature over that. Ask for the same
 * feed twice and every URL is different, so a cache keyed on the URI stored
 * every video twice and served none of them from disk — the cache was pure
 * cost. Keyed on host and path instead, one object in the bucket is one entry
 * for as long as it sits there.
 *
 * Safe because the path is what identifies the object: the query string is
 * proof of permission, and permission is checked when the bytes are fetched,
 * not when they are read back from a cache the app already wrote.
 */
@OptIn(UnstableApi::class)
private object PathCacheKeys : CacheKeyFactory {
    override fun buildCacheKey(dataSpec: DataSpec): String {
        val path = dataSpec.uri.path

        return if (path.isNullOrEmpty()) {
            dataSpec.uri.toString()
        } else {
            "${dataSpec.uri.host.orEmpty()}$path"
        }
    }
}

/** How far ahead to warm, and how much of each, on one kind of line. */
data class WarmPlan(
    val ahead: Int,
    val firstBytes: Long,
    val restBytes: Long,
    val delayMs: Long,
)

@OptIn(UnstableApi::class)
class ShortsPlayer(
    context: Context,
    httpClient: OkHttpClient,
) {

    /**
     * The engine the feed draws.
     *
     * Exposed rather than wrapped: the screen needs to hand it to a PlayerView
     * and nothing is gained by proxying twenty methods.
     */
    val exo: ExoPlayer

    /**
     * Why the current video is not playing, when it is not.
     *
     * A feed with no error surface is a feed that answers every failure with
     * the same black rectangle: a video whose URL the bucket refused, one this
     * phone cannot decode, and one still arriving all look identical, and the
     * only thing left to do about any of them is wait. This carries the reason
     * to the screen, HTTP status included, so the answer to "it never loads"
     * is a sentence rather than a guess.
     */
    private val _failure = MutableStateFlow<String?>(null)
    val failure: StateFlow<String?> = _failure.asStateFlow()

    private val looper = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_READY) _failure.value = null

            // A short loops until it is swiped away. Done here rather than with
            // REPEAT_MODE_ONE, which would be one line and would also switch
            // off preloading of the next video — see the note above.
            if (state == Player.STATE_ENDED) ended()
        }

        // With pauseAtEndOfMediaItems the end of any video but the last is a
        // pause, not STATE_ENDED; this is where those loop or move on.
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) ended()
        }

        override fun onPlayerError(error: PlaybackException) {
            _failure.value = explain(error)
        }
    }

    /* ── Warming the ones that have not been swiped to yet ───────────── */

    /**
     * Held rather than left inside the scope.
     *
     * Cancelling through it is a member call, so the one `cancel()` in this
     * file that matters — the writer's — has exactly one candidate. Importing
     * the coroutine `cancel` extension would put two more in scope for every
     * receiver in the file, which is a footgun for a line that must work.
     */
    private val warmingJob = SupervisorJob()

    private val warming = CoroutineScope(Dispatchers.IO + warmingJob)

    /**
     * How many bytes of each video are already down, by cache key.
     *
     * Recorded only once a write has finished. The first version marked a
     * video as warmed before writing it, so a swipe that cancelled the write
     * halfway left it marked forever and it was never warmed again.
     */
    private val warmed = ConcurrentHashMap<String, Long>()

    private val appContext = context.applicationContext

    /**
     * The player's own throughput estimate, shared so the warmer can read it.
     *
     * The process-wide instance: it remembers the connection across visits
     * to the feed instead of starting every visit from a guess.
     */
    private val bandwidth: DefaultBandwidthMeter = DefaultBandwidthMeter.getSingletonInstance(context)

    /**
     * What the warmer itself measured, bits per second, smoothed.
     *
     * The player's estimate only moves while the player downloads; the
     * warmer moves far more bytes than the player on a fast swipe, so its
     * own figure is the fresher one when there is one.
     */
    @Volatile
    private var measuredBps: Long = 0L

    private var warmJob: Job? = null

    /** Cancellable from any thread, which is the point of holding it. */
    @Volatile
    private var writer: CacheWriter? = null

    private lateinit var cacheSource: CacheDataSource.Factory

    init {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                MIN_BUFFER_MS,
                MAX_BUFFER_MS,
                BUFFER_FOR_PLAYBACK_MS,
                BUFFER_AFTER_REBUFFER_MS,
            )
            // Seconds rather than bytes, so a 20 Mbps clip and a 2 Mbps one
            // both start after the same amount of *video* rather than the same
            // number of megabytes.
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val http = OkHttpDataSource.Factory(httpClient).setUserAgent(USER_AGENT)

        val cached = CacheDataSource.Factory()
            .setCache(cacheOf(context))
            .setCacheKeyFactory(PathCacheKeys)
            .setUpstreamDataSourceFactory(DefaultDataSource.Factory(context, http))
            // A half-written entry must never be served as if it were whole:
            // on a swipe mid-download the write is abandoned, and without this
            // the next view would read a truncated file as a complete one.
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        // The same cache and the same keys the player reads through, so a head
        // pulled down early is a head the player finds already there.
        cacheSource = cached

        exo = ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .setBandwidthMeter(bandwidth)
            .setMediaSourceFactory(DefaultMediaSourceFactory(cached))
            // Otherwise the end of one video runs straight into the next one
            // under the viewer's thumb, which the pager has not moved to.
            .setPauseAtEndOfMediaItems(true)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_OFF
                playWhenReady = true
                addListener(looper)
            }
    }

    /**
     * Point the playlist at this feed.
     *
     * Appends rather than replaces when the list has only grown, so paging in
     * the next ten videos does not interrupt the one playing.
     */
    fun setFeed(urls: List<String>, startAt: Int) {
        if (urls.isEmpty()) {
            exo.clearMediaItems()
            return
        }

        if (exo.mediaItemCount == 0) {
            exo.setMediaItems(urls.map(MediaItem::fromUri), startAt.coerceIn(0, urls.lastIndex), 0L)
            exo.prepare()
            return
        }

        if (exo.mediaItemCount < urls.size) {
            exo.addMediaItems(urls.drop(exo.mediaItemCount).map(MediaItem::fromUri))
        }
    }

    /**
     * Called when the current video reaches its end and [autoAdvance] is on —
     * the screen scrolls to the next page. Otherwise the video loops.
     */
    var onEnded: (() -> Unit)? = null

    /** Whether the end of a video moves on rather than looping. */
    var autoAdvance: Boolean = false

    /** How many times the current video has looped since it was opened. */
    var loops: Int = 0
        private set

    /**
     * How much of the current video has been seen, for the watch events
     * (plan C1): every finished loop counts a whole length, plus where the
     * playhead is now. Read before [playPage] moves on.
     */
    fun watchedNow(): Pair<Long, Long> {
        val duration = exo.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0 } ?: 0L
        val position = exo.currentPosition.coerceAtLeast(0L)
        return (loops * duration + position) to duration
    }

    private fun ended() {
        val next = onEnded
        if (autoAdvance && next != null && exo.currentMediaItemIndex < exo.mediaItemCount - 1) {
            next()
            return
        }
        loops++
        exo.seekTo(exo.currentMediaItemIndex, 0L)
        exo.playWhenReady = true
    }

    /** Playback speed for every video until changed; kept across pages. */
    fun setSpeed(speed: Float) {
        exo.setPlaybackSpeed(speed)
    }

    /** Data saver: caps the picked rendition to 540×960. */
    fun setDataSaver(on: Boolean) {
        val builder = exo.trackSelectionParameters.buildUpon()
        if (on) builder.setMaxVideoSize(DATA_SAVER_W, DATA_SAVER_H) else builder.clearVideoSizeConstraints()
        exo.trackSelectionParameters = builder.build()
    }

    /** Move to one video and play it. */
    fun playPage(page: Int) {
        if (page !in 0 until exo.mediaItemCount) return

        if (exo.currentMediaItemIndex != page) {
            _failure.value = null
            loops = 0
            exo.seekToDefaultPosition(page)
        }

        exo.playWhenReady = true
    }

    /** Try the current video again after it failed. */
    fun retry() {
        _failure.value = null
        exo.prepare()
        exo.playWhenReady = true
    }

    /**
     * Pull the next few videos down before they are asked for, as much of
     * each as the connection can afford.
     *
     * ExoPlayer buffers ahead into the next item on its own, but only into the
     * *next* one and only once the current one is full. That is enough for a
     * steady scroll and not for a fast one: three flicks in two seconds and the
     * fourth video starts from nothing, which is the moment a feed stops
     * feeling instant.
     *
     * So the next ones are written straight into the same cache the player
     * reads through, and how much is written depends on the line ([planFor]):
     * on a fast connection the very next video is fetched whole and the ones
     * after it get a generous head, so a swipe is a read from disk; on a slow
     * one only a small head of the next two, so the video on screen keeps the
     * bandwidth it needs not to stall.
     *
     * Everything here is best-effort. A failure means the video will be
     * fetched the ordinary way, which is what happened before this existed.
     */
    fun warm(urls: List<String>) {
        warmJob?.cancel()
        writer?.cancel()

        val plan = planFor(currentBitrate())

        warmJob = warming.launch {
            // A breath first. The video on screen has the connection to itself
            // until it has a frame to show; only then do the next ones start
            // competing for it. Cancelled by the next swipe like everything
            // else here, so a fast scroll never pays for this wait.
            delay(plan.delayMs)

            urls.take(plan.ahead).forEachIndexed { index, url ->
                ensureActive()

                if (url.isBlank()) return@forEachIndexed

                val bytes = if (index == 0) plan.firstBytes else plan.restBytes
                val spec = DataSpec.Builder().setUri(Uri.parse(url)).setLength(bytes).build()

                // Keyed the same way the player keys it, so "already warmed"
                // means the same thing to both.
                val key = PathCacheKeys.buildCacheKey(spec)
                if ((warmed[key] ?: 0L) >= bytes) return@forEachIndexed

                val started = SystemClock.elapsedRealtime()
                var fetched = 0L

                val done = runCatching {
                    val writing = CacheWriter(cacheSource.createDataSource(), spec, null) { _, _, newBytes ->
                        fetched += newBytes
                    }
                    writer = writing
                    writing.cache()
                }.isSuccess

                if (done) warmed[key] = bytes

                record(fetched, SystemClock.elapsedRealtime() - started)
            }

            writer = null
        }
    }

    /**
     * Fold one transfer into the warmer's own estimate.
     *
     * Only transfers large enough to say something: a few kilobytes are
     * all latency and would read as a terrible line.
     */
    private fun record(bytes: Long, elapsedMs: Long) {
        if (bytes < MIN_SAMPLE_BYTES || elapsedMs <= 0) return

        val sample = bytes * 8 * 1000 / elapsedMs
        val previous = measuredBps
        measuredBps = if (previous == 0L) sample else (previous * 6 + sample * 4) / 10
    }

    /** The best current guess at the line, in bits per second. */
    private fun currentBitrate(): Long {
        val meter = bandwidth.bitrateEstimate
        val own = measuredBps
        val estimate = if (own > 0) own else meter

        // The phone owner asked for less data: honour it whatever the line.
        val saver = runCatching {
            val manager = appContext.getSystemService(ConnectivityManager::class.java)
            manager?.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
        }.getOrDefault(false)

        return if (saver) minOf(estimate, SLOW_BPS - 1) else estimate
    }

    fun release() {
        warmJob?.cancel()
        writer?.cancel()
        warmingJob.cancel()

        exo.removeListener(looper)
        exo.release()
    }

    /**
     * A playback failure in a sentence, with the number that identifies it.
     *
     * The HTTP status is the part worth carrying: a bucket refusing a signed
     * link and a bucket that no longer holds the file are the same black
     * rectangle on screen and two completely different faults underneath.
     */
    private fun explain(failure: PlaybackException): String {
        val cause = failure.cause

        return when {
            cause is HttpDataSource.InvalidResponseCodeException ->
                "Video sunucudan alınamadı (HTTP ${cause.responseCode})."

            cause is HttpDataSource.HttpDataSourceException ->
                "Videoya ulaşılamadı. Bağlantını kontrol et."

            failure.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ->
                "Bu video bu cihazda çözülemedi."

            // The file is shorter than its own header says it is, which is a
            // video that was stored incomplete rather than anything the player
            // can retry its way out of. Saying so is the only useful thing
            // here: "try again" on this one will fail the same way forever.
            failure.errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE ->
                "Bu video eksik yüklenmiş: dosya kendi başlığının söylediğinden kısa. Silip yeniden yüklemek gerekiyor."

            else -> "Video oynatılamadı (${failure.errorCodeName})."
        }
    }

    companion object {
        private const val DATA_SAVER_W = 540
        private const val DATA_SAVER_H = 960
        private const val USER_AGENT = "Animeh/1.0 (Android)"

        private const val MB = 1024L * 1024

        /** At and above this the next video is fetched whole. */
        const val FAST_BPS = 20_000_000L

        /** Below this only a small head of the next two is fetched. */
        const val SLOW_BPS = 6_000_000L

        /** Below this, one small head and nothing more. */
        const val VERY_SLOW_BPS = 1_500_000L

        /** The smallest transfer that counts as a measurement. */
        private const val MIN_SAMPLE_BYTES = 256L * 1024

        /**
         * The warming plan for a line of this speed.
         *
         * "Whole" is capped at [WHOLE_BYTES]: a 720p short of a minute is well
         * under it, and the cap keeps an odd huge upload from eating the
         * cache. Pure, so it can be tested without a player.
         */
        fun planFor(bitsPerSecond: Long): WarmPlan = when {
            bitsPerSecond >= FAST_BPS -> WarmPlan(ahead = 4, firstBytes = WHOLE_BYTES, restBytes = 3 * MB, delayMs = 250)
            bitsPerSecond >= SLOW_BPS -> WarmPlan(ahead = 3, firstBytes = 4 * MB, restBytes = 3 * MB / 2, delayMs = 500)
            bitsPerSecond >= VERY_SLOW_BPS -> WarmPlan(ahead = 2, firstBytes = 3 * MB / 2, restBytes = MB / 2, delayMs = WARM_DELAY_MS)
            else -> WarmPlan(ahead = 1, firstBytes = MB / 2, restBytes = MB / 2, delayMs = 1_200)
        }

        /** The most of one video warmed ahead, even on the fastest line. */
        private const val WHOLE_BYTES = 24L * MB

        /** How long the video on screen gets the connection to itself. */
        private const val WARM_DELAY_MS = 800L

        /**
         * Time-to-first-frame, in milliseconds of buffered media.
         *
         * A quarter of a second. The default is ten times this, and that
         * default is written for a two-hour film where one extra second before
         * the titles is invisible and a stall in the middle is not.
         */
        private const val BUFFER_FOR_PLAYBACK_MS = 250

        /** After a stall, a little more, so it does not stutter twice. */
        private const val BUFFER_AFTER_REBUFFER_MS = 1_000

        /**
         * How far ahead to keep.
         *
         * Small on purpose. A short is seconds long, so buffering a minute of
         * it means buffering the whole thing — and the bytes that would go to
         * it are better spent preloading the *next* video, which is what the
         * viewer's thumb is about to ask for.
         */
        private const val MIN_BUFFER_MS = 2_000
        private const val MAX_BUFFER_MS = 15_000

        /** 256 MB of feed, roughly a long session before anything is evicted. */
        private const val CACHE_BYTES = 256L * 1024 * 1024

        /**
         * One cache per process.
         *
         * SimpleCache locks its directory, so a second instance over the same
         * folder throws. The feed screen is created and destroyed as the user
         * enters and leaves the mode, so this cannot live with the player.
         */
        @Volatile
        private var shared: SimpleCache? = null

        private fun cacheOf(context: Context): SimpleCache =
            shared ?: synchronized(this) {
                shared ?: SimpleCache(
                    File(context.cacheDir, "animehtok"),
                    LeastRecentlyUsedCacheEvictor(CACHE_BYTES),
                    StandaloneDatabaseProvider(context),
                ).also { shared = it }
            }
    }
}
