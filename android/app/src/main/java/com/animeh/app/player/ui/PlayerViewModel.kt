package com.animeh.app.player.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.animeh.app.core.AppError
import com.animeh.app.core.AppResult
import com.animeh.app.core.ClientLog
import com.animeh.app.core.UiState
import com.animeh.app.data.prefs.SettingsStore
import com.animeh.app.data.repository.CatalogRepository
import com.animeh.app.data.repository.LibraryRepository
import com.animeh.app.domain.Episode
import com.animeh.app.domain.Playback
import com.animeh.app.domain.Work
import com.animeh.app.player.PlaybackController
import com.animeh.app.player.ads.AdBreakController
import com.animeh.app.player.ads.AdBreakState
import com.animeh.app.player.QualitySelection
import com.animeh.app.social.WatchPartySession
import dagger.hilt.android.lifecycle.HiltViewModel
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Drives one episode.
 *
 * Owns the loading of the playback payload and the wiring between the
 * controller and the repositories; the controller itself owns the media state
 * so it survives a configuration change without re-preparing.
 */
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val catalogRepository: CatalogRepository,
    private val libraryRepository: LibraryRepository,
    private val settingsStore: SettingsStore,
    val controller: PlaybackController,
    val adBreak: AdBreakController,
    private val party: WatchPartySession,
) : ViewModel() {

    private val _loadState = MutableStateFlow<UiState<Playback>>(UiState.Loading)
    val loadState: StateFlow<UiState<Playback>> = _loadState.asStateFlow()

    val playerState = controller.state
    val adState = adBreak.state
    val cues = controller.cues
    val typefaces = controller.typefaces
    val assLines = controller.assLines
    val script = controller.script

    /**
     * How much of the script's own size to draw.
     *
     * Read here rather than in the composable so it follows the setting while
     * an episode is on screen — the whole point of the control is to see the
     * effect of moving it.
     */
    val subtitleScale: StateFlow<Float> = settingsStore.settings
        .map { it.subtitleScale }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 1f)

    /**
     * Every episode of the season being watched.
     *
     * The player used to know only the one before and the one after, which is
     * all a fullscreen picture needs. The episode page is a list, so it needs
     * the list.
     */
    private val _episodes = MutableStateFlow<List<Episode>>(emptyList())
    val episodes: StateFlow<List<Episode>> = _episodes.asStateFlow()

    /**
     * Whether this series is on the watchlist, followed live.
     *
     * From the local table rather than the payload: the button has to change
     * the instant it is pressed, and the row is written before the server is
     * told.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val inWatchlist: StateFlow<Boolean> = _loadState
        .flatMapLatest { state ->
            val workId = (state as? UiState.Success)?.data?.work?.id ?: 0L
            if (workId > 0) libraryRepository.isInWatchlist(workId) else flowOf(false)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Put this series on the watchlist, or take it off. */
    fun setWatchlisted(wanted: Boolean) {
        val workId = (_loadState.value as? UiState.Success)?.data?.work?.id ?: return

        viewModelScope.launch { libraryRepository.toggleWatchlist(workId, wanted) }
    }

    /** Fill the picture, or hand the screen back to the page around it. */
    fun setFullscreen(value: Boolean) = controller.setFullscreen(value)

    /**
     * Resize the subtitles, from inside the player.
     *
     * The same preference the Settings screen writes, so a size chosen here
     * is the size every episode gets afterwards. It has to be: a script that
     * types at 80 units against a height of 1080 is asking for a line seven
     * per cent of the screen tall, and a viewer who has decided that is too
     * big has decided it for more than one episode.
     */
    fun setSubtitleScale(value: Float) {
        viewModelScope.launch { settingsStore.setSubtitleScale(value) }
    }

    /**
     * Open a watch party on the episode being watched.
     *
     * @param onOpened called with the room's code, which is what the link into
     *   the room screen is built from. Not called when the room could not be
     *   opened; the player carries on playing, which is the right failure.
     */
    fun openRoom(onOpened: (String) -> Unit) {
        val episodeId = currentEpisodeId
        if (episodeId <= 0) return

        viewModelScope.launch {
            val result = party.open(episodeId)

            if (result is AppResult.Success) onOpened(result.data.code)
        }
    }

    /**
     * The episode this player is on.
     *
     * Set by [open] rather than read from the activity's arguments: the screen
     * can be handed a new episode without being created again, so the screen
     * is the one place that says which episode is playing.
     */
    private var currentEpisodeId: Long = 0L
    private var currentWorkId: Long = 0L

    init {
        controller.attach(viewModelScope, this)

        // Followed rather than read once: the switches live in Settings, and a
        // viewer who turns one on there and comes back to an episode already
        // playing should hear it change.
        viewModelScope.launch {
            settingsStore.settings.collect { settings ->
                controller.setAudioEffects(
                    spatial = settings.spatialAudio,
                    strength = settings.spatialStrength,
                    rotary = settings.rotaryAudio,
                    speed = settings.rotarySpeed,
                )
            }
        }

        // Ad breaks are driven from here rather than from the controller,
        // which is deliberately only a media engine and has no business
        // knowing that advertising exists.
        viewModelScope.launch {
            controller.state.collect { state ->
                if (!state.phase.isPlaying) return@collect

                // Never during a watch party. The break would pause this
                // viewer, that pause would be published to the room, and
                // everybody else's episode would stop for an ad they cannot
                // see. Synchronised playback and an interruption one person
                // gets are not compatible, so the room wins.
                if (party.room.value != null) return@collect

                if (!adBreak.dueNow(viewModelScope, state.positionMs, state.durationMs)) return@collect

                controller.pause()

                adBreak.begin(viewModelScope) {
                    // Resumed whatever the outcome — an ad that played, one
                    // that never arrived, one that would not decode. The
                    // viewer came for the episode.
                    controller.play()
                }
            }
        }

        controller.onProgress = { position, duration, watched ->
            viewModelScope.launch {
                libraryRepository.recordProgress(
                    currentEpisodeId,
                    currentWorkId,
                    position,
                    duration,
                    watched,
                )
            }
        }

        controller.onCompleted = {
            viewModelScope.launch {
                val state = controller.state.value
                if (state.autoplayNext) {
                    state.next?.let { open(it.id) }
                }
            }
        }
    }

    /**
     * The work whose adult-content warning is waiting to be answered.
     *
     * The anime page asks first and is where the warning is meant to appear,
     * but playback also starts from a home rail, the library, a resumed
     * episode and autoplay into the next one — so the last gate before the
     * media loads is here, where every one of those routes passes.
     */
    private val _adultGate = MutableStateFlow<Work?>(null)
    val adultGate: StateFlow<Work?> = _adultGate.asStateFlow()

    /** Series accepted in this player, on top of what was accepted before. */
    private var acknowledgedWorkId: Long = 0

    /** The room this device is in, for the screen to draw. */
    val room = party.room

    private var roomJob: Job? = null

    private var publishJob: Job? = null

    /**
     * The fetch of the current episode's payload.
     *
     * Held so a second open cancels the first rather than racing it: the
     * screen can be told to open an episode again — a new intent, a retry, a
     * resume — and two payloads arriving in either order would hand the engine
     * two sources.
     */
    private var loadJob: Job? = null

    /**
     * The last state a remote device asked for, and when.
     *
     * This is the echo guard, and it has to be a record rather than a flag.
     * Applying a remote pause reaches ExoPlayer, whose own listener then
     * changes the local state — asynchronously, after any `applying = false`
     * would already have run. Comparing what is about to be published against
     * what was just received catches the echo whenever it arrives, and lets a
     * genuinely different action through immediately.
     */
    private var appliedPlaying: Boolean? = null
    private var appliedAt = 0L

    /** What to run once the warning is answered. */
    private var pendingStart: (() -> Unit)? = null

    /**
     * Follow the room, and tell it where this device is.
     *
     * Two guards keep this from turning into a feedback loop. A state written
     * by this device is ignored, or applying a remote pause would fire the
     * local pause listener and write the state again for ever. And a position
     * within a couple of seconds of the local one is not seeked to, because
     * two devices are never frame-identical and correcting a 300ms difference
     * would make both of them stutter continuously.
     */
    private fun followRoom() {
        roomJob?.cancel()

        // Subscribed unconditionally rather than only when a room is already
        // open: the flow follows the room, so a party started after playback
        // began is picked up without anything having to re-subscribe.
        roomJob = viewModelScope.launch {
            party.playback().collect { remote ->
                if (remote.by.isBlank() || remote.by == party.uid) return@collect
                if (remote.episodeId != 0L && remote.episodeId != currentEpisodeId) return@collect

                appliedPlaying = remote.playing
                appliedAt = SystemClock.elapsedRealtime()

                // Play state first, position second. Somebody who pressed
                // pause is waiting for the picture to stop, and seeking a
                // network stream can take seconds to re-buffer — doing that
                // first is what made a pause look several seconds late.
                //
                // But only once this player has started. Pausing one that is
                // still opening leaves a screen with no picture, no spinner
                // and nothing to press: `Paused` is not a loading state, so
                // the UI stops saying anything is happening. That is what
                // opening an episode inside a room looked like.
                if (controller.state.value.phase.isSettled) {
                    applyRemotePlayback(remote.playing)
                } else {
                    // Held rather than dropped, so a pause pressed while this
                    // device was still loading still lands.
                    launch {
                        val settled = withTimeoutOrNull(SETTLE_TIMEOUT_MS) {
                            controller.state.first { it.phase.isSettled }
                        }

                        if (settled != null) applyRemotePlayback(remote.playing)
                    }
                }

                val drift = kotlin.math.abs(controller.state.value.positionMs - remote.positionMs)
                if (drift > SYNC_TOLERANCE_MS) {
                    controller.seekTo(remote.positionMs)
                }
            }
        }
    }

    /**
     * Tell the room whenever this device starts or stops playing.
     *
     * Driven by the controller's state rather than by the buttons, so a pause
     * from the notification, a headset, an incoming call or the end of an
     * episode reaches the room like any other — pressing pause on the screen
     * was previously the only thing anyone else heard about.
     */
    private fun publishLocalPlayback() {
        publishJob?.cancel()

        publishJob = viewModelScope.launch {
            var last: Boolean? = null

            controller.state.collect { state ->
                // Only states somebody chose. Preparing and buffering both
                // report "not playing", and announcing either of those to the
                // room is how opening an episode told everyone else to stop —
                // including, on the way in, the device that had just opened it.
                if (!state.phase.isSettled) return@collect

                val playing = state.phase.isPlaying

                if (playing == last) return@collect

                val first = last == null
                last = playing

                if (party.room.value == null) return@collect

                // The first settled state is where this player arrived, not a
                // change anybody made, so it is not announced — with one
                // exception. Whoever opened the room sets where the room
                // starts, and without that a device joining later has nothing
                // to sync to and sits at its own resume position.
                //
                // Only the playing half of it, and only from the host. A first
                // state published as a pause is what told everybody else to
                // stop the moment somebody opened an episode; a guest's
                // arrival published at all would drag the room back to
                // wherever that one phone happened to resume from.
                if (first && !(playing && party.isHost)) return@collect

                // The echo of a remote change, arriving through ExoPlayer's
                // own listener a moment after it was applied.
                val echo = appliedPlaying == playing &&
                    SystemClock.elapsedRealtime() - appliedAt < ECHO_WINDOW_MS

                if (!echo) {
                    party.publish(state.positionMs, playing, currentEpisodeId)
                }
            }
        }
    }

    /** Put this player into the state the room is in. */
    private fun applyRemotePlayback(playing: Boolean) {
        if (playing == controller.state.value.phase.isPlaying) return

        if (playing) controller.play() else controller.pause()
    }

    /** Tell the room where the playhead was just moved to. */
    fun broadcast() {
        if (party.room.value == null) return

        val state = controller.state.value
        party.publish(state.positionMs, state.phase.isPlaying, currentEpisodeId)
    }

    fun confirmAdult() {
        val workId = _adultGate.value?.id ?: 0
        acknowledgedWorkId = workId

        // Remembered where the anime page reads it too, so accepting here does
        // not leave the page asking again next time.
        if (workId > 0) {
            viewModelScope.launch { settingsStore.acknowledgeAdult(workId) }
        }

        _adultGate.value = null
        pendingStart?.invoke()
        pendingStart = null
    }

    /** Declining leaves nothing loaded; the activity closes itself. */
    fun declineAdult() {
        _adultGate.value = null
        pendingStart = null
    }

    /**
     * Re-take the engine, and reload if it was taken down while away.
     *
     * The engine is one object shared by every player screen, and the screen
     * that closes tears it down. A screen that is only *stopped* — the player
     * activity is `singleTask`, so it can be brought back to the front rather
     * than created again — comes back to a composition that is still alive
     * over an engine that is not: nothing attached, nothing loaded, and no
     * `onCreate` to start any of it again. That is a black screen showing
     * 0:00 with a play button that does nothing.
     */
    fun restore() {
        controller.attach(viewModelScope, this)

        if (currentEpisodeId <= 0) return

        // Already on its way, or waiting on the viewer to answer the warning.
        if (loadJob?.isActive == true || _adultGate.value != null) return

        // `episode` is the payload the engine last accepted, so this asks
        // "does the engine still hold this episode" rather than "did the fetch
        // once succeed" — which stays true long after a release.
        if (controller.state.value.episode == null) open(currentEpisodeId)
    }

    /** The viewer skipped the ad. */
    fun skipAd() = adBreak.skip()

    /**
     * The viewer tapped the ad.
     *
     * The address is handed back rather than opened here: a ViewModel that
     * starts activities is a ViewModel that cannot be tested, and the screen
     * already knows how to open a link.
     */
    fun adClicked(): String? = adBreak.clicked()

    fun open(episodeId: Long) {
        // Break three of the last episode says nothing about this one, and an
        // ad that is mid-flight belongs to a player that is about to be
        // handed a different file.
        adBreak.reset()

        currentEpisodeId = episodeId
        _loadState.value = UiState.Loading

        if (episodeId <= 0) {
            // Nothing to fetch and nothing to play. Said out loud, because the
            // alternative is a screen that waits forever for a request that
            // was never made.
            _loadState.value = UiState.Error(AppError.Video("bölüm kimliği yok"))
            ClientLog.record("Oynatıcı açılamadı", "Bölüm kimliği geçersiz: $episodeId")
            return
        }

        loadJob?.cancel()

        loadJob = viewModelScope.launch {
            val settings = settingsStore.settings.first()

            when (val result = catalogRepository.playback(episodeId)) {
                is AppResult.Success -> {
                    val playback = result.data
                    currentWorkId = playback.work.id
                    _loadState.value = UiState.Success(playback)

                    // The local position wins over the server's: it is written
                    // before the server hears about it, so on a device that has
                    // been offline it is the more recent of the two.
                    val local = libraryRepository.localProgress(episodeId)
                    val resume = when {
                        local != null && local.isResumable -> local.positionSeconds
                        playback.resume?.isResumable == true -> playback.resume.positionSeconds
                        else -> 0
                    }

                    // Whichever side has seen more of the episode: the phone
                    // may hold time the server has not been told about yet.
                    val watched = maxOf(
                        local?.watchedSeconds ?: 0,
                        playback.resume?.watchedSeconds ?: 0,
                    )

                    val start = {
                        controller.load(
                            source = playback,
                            preferredQuality = qualityFrom(settings.defaultQuality),
                            subtitlesEnabled = settings.subtitlesEnabled,
                            subtitleLanguage = settings.subtitleLanguage,
                            dataSaver = settings.dataSaver,
                            autoplayNext = settings.autoplayNext,
                            speed = settings.playbackSpeed,
                            startPositionSeconds = resume,
                            alreadyWatchedSeconds = watched,
                        )
                    }

                    // Nothing is loaded until the question is answered: asking
                    // over a video that is already playing is not a warning.
                    // The anime page asks first and remembers the answer;
                    // this is the backstop for every other route into
                    // playback — a home rail, the library, a resumed episode,
                    // autoplay into the next one, a room invitation.
                    val accepted = acknowledgedWorkId == playback.work.id ||
                        playback.work.id in settingsStore.acknowledgedAdult.first()

                    if (playback.work.adult && !accepted) {
                        pendingStart = start
                        _adultGate.value = playback.work
                    } else {
                        start()
                    }

                    followRoom()
                    publishLocalPlayback()

                    // After the payload, not with it: the episode page can
                    // draw its header from what has already arrived while
                    // this is still on its way.
                    launch { loadEpisodes(playback) }
                }

                is AppResult.Failure -> {
                    _loadState.value = UiState.Error(result.error)
                }
            }
        }

        // A payload fetch that threw used to end the coroutine and nothing
        // else: the state stayed `Loading`, the engine stayed empty, and the
        // screen stayed black for ever. Whatever went wrong, the screen says
        // so and offers the retry.
        loadJob?.invokeOnCompletion { cause ->
            if (cause == null || cause is CancellationException) return@invokeOnCompletion

            ClientLog.record("Bölüm açılamadı ($episodeId)", cause.stackTraceToString())
            _loadState.value = UiState.Error(AppError.Video(cause.message ?: cause::class.java.simpleName))
        }
    }

    /**
     * The season this episode belongs to, for the list under the player.
     *
     * Silent on failure: the page has a player, a header and a synopsis
     * without it, and an error banner over a working screen because a second
     * request was slow is not worth the noise.
     */
    private suspend fun loadEpisodes(playback: Playback) {
        val result = catalogRepository.episodes(
            workId = playback.work.id,
            season = playback.episode.seasonNumber,
        )

        if (result is AppResult.Success) _episodes.value = result.data.value
    }

    fun playNext() {
        controller.state.value.next?.let { open(it.id) }
    }

    fun playPrevious() {
        controller.state.value.previous?.let { open(it.id) }
    }

    fun setQuality(selection: QualitySelection) {
        controller.setQuality(selection)
        viewModelScope.launch {
            settingsStore.setQuality(
                when (selection) {
                    is QualitySelection.Auto -> "auto"
                    is QualitySelection.Fixed -> selection.height.toString()
                }
            )
        }
    }

    fun setSpeed(speed: Float) {
        controller.setSpeed(speed)
        viewModelScope.launch { settingsStore.setPlaybackSpeed(speed) }
    }

    fun retry() {
        if (_loadState.value is UiState.Error) open(currentEpisodeId) else controller.retry()
    }

    override fun onCleared() {
        controller.release(this)
        super.onCleared()
    }

    private fun qualityFrom(stored: String): QualitySelection =
        stored.toIntOrNull()?.let { QualitySelection.Fixed(it) } ?: QualitySelection.Auto

    private companion object {
        /**
         * How far apart two devices may drift before one is corrected.
         *
         * Two phones on different connections are never frame-identical, and
         * chasing a 300ms difference makes both of them stutter forever. Two
         * seconds is under a sentence of dialogue.
         */
        const val SYNC_TOLERANCE_MS = 2_000L

        /**
         * How long a local change is treated as the echo of a remote one.
         *
         * Long enough to cover ExoPlayer telling us what we just told it,
         * short enough that somebody pressing pause a moment after being
         * paused is still heard.
         */
        const val ECHO_WINDOW_MS = 1_500L

        /**
         * How long to wait for this player to start before giving up on
         * applying a room's play state to it. Longer than an ordinary open,
         * short enough that a failed one does not leave the wait hanging.
         */
        const val SETTLE_TIMEOUT_MS = 15_000L
    }
}
