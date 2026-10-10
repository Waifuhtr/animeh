package com.animeh.app.novel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.animeh.app.core.AppResult
import com.animeh.app.core.UiState
import com.animeh.app.data.remote.dto.ChapterTextDto
import com.animeh.app.data.remote.dto.NovelImageDto
import com.animeh.app.data.repository.LibraryRepository
import com.animeh.app.data.repository.NovelRepository
import com.animeh.app.domain.Episode
import com.animeh.app.domain.Work
import com.animeh.app.domain.toDomain
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@Immutable
data class NovelReaderState(
    val work: Work? = null,
    val chapter: Episode? = null,
    val blocks: List<NovelMarkup.Block> = emptyList(),
    val images: Map<String, NovelImageDto> = emptyMap(),
    val next: Episode? = null,
    val previous: Episode? = null,
    /** The block to open at, where the reader left off. */
    val resumeIndex: Int = 0,
)

/**
 * The novel reader's state, and the progress it reports.
 *
 * Progress is a share of the chapter, measured in characters — see
 * [NovelMarkup.fractionAt] — and reported as that share of the chapter's
 * reading time, which is what the history table counts for a novel. The
 * furthest point reached is what counts, exactly as in the manga reader:
 * scrolling back to re-read a line does not un-read the chapter.
 */
@HiltViewModel
class NovelReaderViewModel @Inject constructor(
    private val novels: NovelRepository,
    private val library: LibraryRepository,
    val settingsStore: NovelReaderSettingsStore,
) : ViewModel() {

    private val _state = MutableStateFlow<UiState<NovelReaderState>>(UiState.Loading)
    val state: StateFlow<UiState<NovelReaderState>> = _state.asStateFlow()

    /** How far through, 0..1, for the progress bar. */
    private val _fraction = MutableStateFlow(0f)
    val fraction: StateFlow<Float> = _fraction.asStateFlow()

    val settings = settingsStore.settings

    private var chapterId = 0L
    private var furthest = 0f
    private var reportJob: Job? = null

    fun open(id: Long) {
        if (id <= 0 || (id == chapterId && _state.value is UiState.Success)) return

        chapterId = id
        furthest = 0f
        _fraction.value = 0f
        _state.value = UiState.Loading

        viewModelScope.launch {
            _state.value = when (val result = novels.chapter(id)) {
                is AppResult.Success -> {
                    val state = withContext(Dispatchers.Default) { result.data.toState() }
                    if (state.blocks.isEmpty()) UiState.Empty else UiState.Success(state)
                }
                is AppResult.Failure -> UiState.Error(result.error)
            }

            (_state.value as? UiState.Success)?.data?.let { state ->
                val start = NovelMarkup.fractionAt(state.blocks, state.resumeIndex)
                furthest = start
                _fraction.value = start
            }
        }
    }

    /** Called as the text scrolls: the first visible block and how far into it. */
    fun onScroll(index: Int, withinBlock: Float) {
        val state = (_state.value as? UiState.Success)?.data ?: return

        // The last block on screen being the last block means the end has
        // been reached, whatever the first visible one is.
        val fraction = NovelMarkup.fractionAt(state.blocks, index, withinBlock)
        _fraction.value = fraction

        if (fraction > furthest + 0.005f) {
            furthest = fraction
            scheduleReport()
        }
    }

    /** The end of the chapter came into view. */
    fun onReachedEnd() {
        if (furthest < 1f) {
            furthest = 1f
            _fraction.value = 1f
            scheduleReport()
        }
    }

    private fun scheduleReport() {
        reportJob?.cancel()
        reportJob = viewModelScope.launch {
            delay(REPORT_DELAY_MS)
            report()
        }
    }

    /** Whatever has not been sent, on the way out. */
    fun flush() {
        reportJob?.cancel()
        // Not cancelled with the screen: leaving the reader is exactly when
        // the last position is sent, and the view model is cleared right
        // after — a plain launch would be cancelled mid-request.
        viewModelScope.launch(NonCancellable) { report() }
    }

    private suspend fun report() {
        val state = (_state.value as? UiState.Success)?.data ?: return
        val chapter = state.chapter ?: return

        novels.reportProgress(
            workId = chapter.workId,
            chapterId = chapter.id,
            readingSeconds = chapter.durationSeconds,
            fraction = _fraction.value,
            furthest = furthest,
        )
    }

    fun toggleFavourite() {
        val work = (_state.value as? UiState.Success)?.data?.work ?: return
        viewModelScope.launch { library.toggleFavorite(work.id, !work.isFavorite) }
    }

    fun updateSettings(transform: (NovelReaderSettings) -> NovelReaderSettings) = settingsStore.update(transform)

    private fun ChapterTextDto.toState(): NovelReaderState {
        val blocks = NovelMarkup.parse(body)
        val chapter = this.chapter.toDomain()

        // Where they left off, unless they finished it — then from the top.
        val resume = progress
            ?.takeIf { !it.completed && it.total > 0 }
            ?.let { NovelMarkup.indexAt(blocks, it.position.toFloat() / it.total) }
            ?: 0

        return NovelReaderState(
            work = work.toDomain(),
            chapter = chapter,
            blocks = blocks,
            images = images,
            next = next?.toDomain(),
            previous = previous?.toDomain(),
            resumeIndex = resume,
        )
    }

    private companion object {
        const val REPORT_DELAY_MS = 2000L
    }
}
