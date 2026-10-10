package com.animeh.app.ui.screens.admin

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.animeh.app.core.AppResult
import com.animeh.app.core.explain
import com.animeh.app.data.remote.dto.NovelChapterRequest
import com.animeh.app.data.remote.dto.NovelImageDto
import com.animeh.app.data.repository.JikanRepository
import com.animeh.app.data.remote.dto.JikanHitDto
import com.animeh.app.data.remote.dto.JikanSearchDto
import com.animeh.app.data.repository.NovelRepository
import com.animeh.app.domain.KIND_ANIME
import com.animeh.app.novel.EpubParser
import com.animeh.app.novel.ImportedBook
import com.animeh.app.novel.ImportedChapter
import com.animeh.app.novel.NovelMarkup
import com.animeh.app.novel.PdfImporter
import com.animeh.app.novel.TextImporter
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** One line of the novel chapter list. */
@Immutable
data class NovelChapterRow(
    val id: Long,
    val number: String,
    val numberValue: Double,
    val title: String,
    val words: Int,
    val minutes: Int,
    val published: Boolean,
) {
    val label: String get() = title.ifBlank { "Bölüm $number" }
}

@Immutable
data class AdminNovelChaptersState(
    val title: String = "",
    val chapters: List<NovelChapterRow> = emptyList(),
    val loading: Boolean = true,
    val busy: Boolean = false,
    val message: String? = null,
) {
    val drafts: Int get() = chapters.count { !it.published }
}

/**
 * A novel's chapters: what is there, what is still a draft, and the way to
 * every editor.
 */
@HiltViewModel
class AdminNovelChaptersViewModel @Inject constructor(
    private val novels: NovelRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val workId: Long = savedStateHandle["workId"] ?: 0L

    private val _state = MutableStateFlow(AdminNovelChaptersState())
    val state: StateFlow<AdminNovelChaptersState> = _state.asStateFlow()

    private var loadJob: Job? = null

    // Loaded by the screen each time it is shown — coming back from the
    // editor or an import has to show what changed — so not here as well.

    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            // The spinner only the first time; a refresh keeps the list up.
            _state.update { it.copy(loading = it.chapters.isEmpty()) }

            when (val result = novels.adminChapters(workId)) {
                is AppResult.Success -> _state.update {
                    it.copy(
                        title = result.data.work.title,
                        chapters = result.data.items.map { row ->
                            NovelChapterRow(
                                id = row.id,
                                number = row.numberLabel.ifBlank { row.number.toString() },
                                numberValue = row.numberLabel.replace(',', '.').toDoubleOrNull() ?: row.number.toDouble(),
                                title = row.title,
                                words = row.wordCount,
                                minutes = (row.durationSeconds + 59) / 60,
                                published = row.published,
                            )
                        },
                        loading = false,
                    )
                }

                is AppResult.Failure -> _state.update { it.copy(loading = false, message = result.error.explain()) }
            }
        }
    }

    fun setPublished(id: Long, published: Boolean) {
        viewModelScope.launch {
            // Shown at once; put back if the server refuses.
            _state.update { state -> state.copy(chapters = state.chapters.map { if (it.id == id) it.copy(published = published) else it }) }

            if (novels.setPublished(id, published) is AppResult.Failure) {
                _state.update { state ->
                    state.copy(
                        chapters = state.chapters.map { if (it.id == id) it.copy(published = !published) else it },
                        message = "Yayın durumu değiştirilemedi.",
                    )
                }
            }
        }
    }

    /** Every draft, out at once — the last step after checking an import. */
    fun publishAllDrafts() {
        val drafts = _state.value.chapters.filter { !it.published }
        if (drafts.isEmpty()) return

        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            var failed = 0
            for (draft in drafts) {
                if (novels.setPublished(draft.id, true) is AppResult.Failure) failed++
            }
            _state.update {
                it.copy(
                    busy = false,
                    message = if (failed == 0) "${drafts.size} bölüm yayınlandı." else "$failed bölüm yayınlanamadı.",
                )
            }
            load()
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch {
            when (val result = novels.delete(id)) {
                is AppResult.Success -> {
                    _state.update { it.copy(message = "Bölüm silindi.") }
                    load()
                }
                is AppResult.Failure -> _state.update { it.copy(message = result.error.explain()) }
            }
        }
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }
}

/* ── The editor ──────────────────────────────────────────────────────── */

@Immutable
data class NovelEditorState(
    val loading: Boolean = true,
    val chapterId: Long = 0,
    val number: String = "1",
    val title: String = "",
    val body: String = "",
    val published: Boolean = false,
    val images: Map<String, NovelImageDto> = emptyMap(),
    val saving: Boolean = false,
    val uploadingImage: Boolean = false,
    val dirty: Boolean = false,
    val message: String? = null,
    /** A picture reference to put at the cursor; consumed by the screen. */
    val pendingInsert: String? = null,
)

/**
 * One chapter, edited on the server.
 *
 * The same editor serves a chapter typed in from scratch and one that came
 * from an EPUB or a PDF and needs its typos fixed before it goes out — which
 * is why an imported chapter arrives as a draft.
 */
@HiltViewModel
class AdminNovelEditorViewModel @Inject constructor(
    private val novels: NovelRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val workId: Long = savedStateHandle["workId"] ?: 0L

    private val _state = MutableStateFlow(NovelEditorState(chapterId = savedStateHandle["chapterId"] ?: 0L))
    val state: StateFlow<NovelEditorState> = _state.asStateFlow()

    init {
        load()
    }

    private fun load() {
        viewModelScope.launch {
            val id = _state.value.chapterId

            if (id <= 0) {
                // A new chapter takes the number after the last one.
                val next = when (val list = novels.adminChapters(workId)) {
                    is AppResult.Success -> list.data.items.maxOfOrNull {
                        it.numberLabel.replace(',', '.').toDoubleOrNull() ?: it.number.toDouble()
                    }?.let { kotlin.math.floor(it).toInt() + 1 } ?: 1
                    is AppResult.Failure -> 1
                }
                _state.update { it.copy(loading = false, number = next.toString()) }
                return@launch
            }

            when (val result = novels.adminChapter(id)) {
                is AppResult.Success -> _state.update {
                    val chapter = result.data.chapter
                    it.copy(
                        loading = false,
                        number = chapter.numberLabel.ifBlank { chapter.number.toString() },
                        title = chapter.title,
                        body = result.data.body,
                        published = chapter.published,
                        images = result.data.images,
                    )
                }
                is AppResult.Failure -> _state.update { it.copy(loading = false, message = result.error.explain()) }
            }
        }
    }

    fun setNumber(value: String) = _state.update { it.copy(number = value, dirty = true) }
    fun setTitle(value: String) = _state.update { it.copy(title = value, dirty = true) }
    fun setBody(value: String) = _state.update { it.copy(body = value, dirty = true) }
    fun setPublished(value: Boolean) = _state.update { it.copy(published = value, dirty = true) }
    fun dismissMessage() = _state.update { it.copy(message = null) }
    fun consumeInsert() = _state.update { it.copy(pendingInsert = null) }

    fun save(onSaved: (() -> Unit)? = null) {
        viewModelScope.launch {
            if (persist()) onSaved?.invoke()
        }
    }

    /** Save now; true when the server took it. */
    private suspend fun persist(): Boolean {
        val state = _state.value
        val number = state.number.trim().replace(',', '.').toDoubleOrNull()

        if (number == null || number <= 0.0) {
            _state.update { it.copy(message = "Bölüm numarası bir sayı olmalı.") }
            return false
        }

        _state.update { it.copy(saving = true) }

        val result = novels.save(
            workId,
            NovelChapterRequest(
                number = number,
                chapterId = state.chapterId,
                title = state.title.trim(),
                body = state.body,
                published = state.published,
                source = "text",
            ),
        )

        return when (result) {
            is AppResult.Success -> {
                val saved = result.data.chapter
                _state.update {
                    it.copy(
                        saving = false,
                        dirty = false,
                        chapterId = saved?.id ?: it.chapterId,
                        message = if (it.published) "Kaydedildi ve yayında." else "Taslak olarak kaydedildi.",
                    )
                }
                true
            }
            is AppResult.Failure -> {
                _state.update { it.copy(saving = false, message = result.error.explain()) }
                false
            }
        }
    }

    /**
     * Upload a picture and put its reference at the cursor.
     *
     * A picture belongs to a chapter, so a chapter that has never been saved
     * is saved first, as a draft.
     */
    fun addImage(uri: Uri) {
        viewModelScope.launch {
            if (_state.value.chapterId <= 0 && (!persist() || _state.value.chapterId <= 0)) return@launch

            _state.update { it.copy(uploadingImage = true) }

            when (val result = novels.uploadImage(_state.value.chapterId, uri)) {
                is AppResult.Success -> _state.update { state ->
                    val image = result.data.image
                    state.copy(
                        uploadingImage = false,
                        images = if (image != null) state.images + (result.data.id.toString() to image) else state.images,
                        pendingInsert = result.data.ref,
                    )
                }
                is AppResult.Failure -> _state.update { it.copy(uploadingImage = false, message = result.error.explain()) }
            }
        }
    }
}

/* ── Importing ───────────────────────────────────────────────────────── */

enum class ImportSource(val label: String, val wire: String) {
    EPUB("EPUB", "epub"),
    PDF("PDF", "pdf"),
    TEXT("TXT", "txt"),
    PASTE("Düz metin", "text"),
}

/** One chapter of an import, as the preview shows it. */
@Immutable
data class ImportItem(
    val key: Int,
    val chapter: ImportedChapter,
    val selected: Boolean,
) {
    val words: Int get() = chapter.wordCount
}

@Immutable
data class NovelImportState(
    val source: ImportSource? = null,
    val fileName: String = "",
    val parsing: Boolean = false,
    val parseProgress: Float = 0f,
    val bookTitle: String = "",
    val bookAuthor: String = "",
    val items: List<ImportItem> = emptyList(),
    val startNumber: String = "1",
    /** Off by default: an import is proof-read before anyone reads it. */
    val publish: Boolean = false,
    val pdfMode: PdfImporter.Mode = PdfImporter.Mode.TEXT,
    val pagesPerChapter: Int = 20,
    val splitByHeadings: Boolean = true,
    val uploading: Boolean = false,
    val uploaded: Int = 0,
    val uploadTotal: Int = 0,
    val finished: Boolean = false,
    val message: String? = null,
) {
    val selectedCount: Int get() = items.count { it.selected }
}

/**
 * Turn a book into chapters, show them, let them be corrected, then send.
 *
 * Everything before "Yükle" happens on the phone: the file is taken apart
 * here, every chapter can be opened and edited — text and pictures — and
 * nothing reaches the server until the list looks right. What is sent arrives
 * as drafts unless "hemen yayınla" was chosen.
 */
@HiltViewModel
class AdminNovelImportViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val novels: NovelRepository,
    private val contentResolver: ContentResolver,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val workId: Long = savedStateHandle["workId"] ?: 0L

    private val _state = MutableStateFlow(NovelImportState())
    val state: StateFlow<NovelImportState> = _state.asStateFlow()

    private var lastUri: Uri? = null
    private var parseJob: Job? = null
    private var nextKey = 0

    init {
        viewModelScope.launch {
            val next = when (val list = novels.adminChapters(workId)) {
                is AppResult.Success -> list.data.items.maxOfOrNull {
                    it.numberLabel.replace(',', '.').toDoubleOrNull() ?: it.number.toDouble()
                }?.let { kotlin.math.floor(it).toInt() + 1 } ?: 1
                is AppResult.Failure -> 1
            }
            _state.update { it.copy(startNumber = next.toString()) }
        }
    }

    fun pick(source: ImportSource, uri: Uri) {
        lastUri = uri
        _state.update { it.copy(source = source, fileName = displayName(uri), finished = false) }
        parse()
    }

    /** Text typed or pasted in, rather than a file. */
    fun paste(text: String) {
        lastUri = null
        val chapters = TextImporter.split(text, _state.value.splitByHeadings)
        _state.update {
            it.copy(
                source = ImportSource.PASTE,
                fileName = "",
                items = chapters.map { chapter -> ImportItem(nextKey++, chapter, true) },
                finished = false,
                message = if (chapters.isEmpty()) "Metin boş." else null,
            )
        }
    }

    fun setPdfMode(mode: PdfImporter.Mode) {
        _state.update { it.copy(pdfMode = mode) }
        if (_state.value.source == ImportSource.PDF) parse()
    }

    fun setPagesPerChapter(pages: Int) {
        _state.update { it.copy(pagesPerChapter = pages.coerceIn(0, 500)) }
        if (_state.value.source == ImportSource.PDF) parse()
    }

    fun setSplitByHeadings(value: Boolean) {
        _state.update { it.copy(splitByHeadings = value) }
        if (_state.value.source == ImportSource.TEXT) parse()
    }

    fun setStartNumber(value: String) = _state.update { it.copy(startNumber = value) }
    fun setPublish(value: Boolean) = _state.update { it.copy(publish = value) }
    fun dismissMessage() = _state.update { it.copy(message = null) }

    fun toggle(key: Int) = _state.update { state ->
        state.copy(items = state.items.map { if (it.key == key) it.copy(selected = !it.selected) else it })
    }

    fun rename(key: Int, title: String) = _state.update { state ->
        state.copy(items = state.items.map { if (it.key == key) it.copy(chapter = it.chapter.copy(title = title)) else it })
    }

    /** Store an edit made in the preview's editor. */
    fun edit(key: Int, title: String, body: String, images: Map<String, ByteArray>) = _state.update { state ->
        state.copy(
            items = state.items.map {
                if (it.key == key) it.copy(chapter = it.chapter.copy(title = title, body = body, images = images)) else it
            }
        )
    }

    /**
     * Join a chapter onto the one before it — the commonest correction: a
     * book whose contents list split one chapter in two.
     */
    fun mergeWithPrevious(key: Int) = _state.update { state ->
        val index = state.items.indexOfFirst { it.key == key }
        if (index <= 0) return@update state

        val previous = state.items[index - 1]
        val current = state.items[index]
        val merged = previous.copy(
            chapter = previous.chapter.copy(
                body = previous.chapter.body + "\n\n" + current.chapter.body,
                images = previous.chapter.images + current.chapter.images,
            )
        )

        state.copy(items = state.items.toMutableList().apply {
            set(index - 1, merged)
            removeAt(index)
        })
    }

    fun selectAll(selected: Boolean) = _state.update { state ->
        state.copy(items = state.items.map { it.copy(selected = selected) })
    }

    /** Leave out what looks like a title page or a copyright notice. */
    fun dropFrontMatter() = _state.update { state ->
        state.copy(items = state.items.map { if (it.chapter.looksLikeFrontMatter) it.copy(selected = false) else it })
    }

    private fun parse() {
        val uri = lastUri ?: return
        val source = _state.value.source ?: return

        parseJob?.cancel()
        parseJob = viewModelScope.launch {
            _state.update { it.copy(parsing = true, parseProgress = 0f, items = emptyList(), message = null) }

            val result = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openInputStream(uri)?.use { input ->
                        when (source) {
                            ImportSource.EPUB -> EpubParser.parse(input)
                            ImportSource.PDF -> PdfImporter.read(
                                context,
                                input,
                                _state.value.pdfMode,
                                _state.value.pagesPerChapter,
                            ) { done, total ->
                                _state.update { it.copy(parseProgress = done.toFloat() / total.coerceAtLeast(1)) }
                            }
                            ImportSource.TEXT, ImportSource.PASTE -> ImportedBook(
                                title = "",
                                author = "",
                                chapters = TextImporter.split(TextImporter.decode(input.readBytes()), _state.value.splitByHeadings),
                            )
                        }
                    } ?: throw IllegalStateException("Dosya açılamadı.")
                }
            }

            result.fold(
                onSuccess = { book ->
                    _state.update {
                        it.copy(
                            parsing = false,
                            bookTitle = book.title,
                            bookAuthor = book.author,
                            items = book.chapters.map { chapter ->
                                ImportItem(nextKey++, chapter, selected = !chapter.looksLikeFrontMatter)
                            },
                            message = if (book.chapters.isEmpty()) "Dosyada bölüm bulunamadı." else null,
                        )
                    }
                },
                onFailure = { error ->
                    _state.update {
                        it.copy(
                            parsing = false,
                            message = when (error) {
                                is OutOfMemoryError -> "Dosya bu telefon için çok büyük."
                                else -> error.message ?: "Dosya okunamadı."
                            },
                        )
                    }
                },
            )
        }
    }

    /** Send every selected chapter, in order, numbered from [NovelImportState.startNumber]. */
    fun upload() {
        val state = _state.value
        val selected = state.items.filter { it.selected }
        val start = state.startNumber.trim().replace(',', '.').toDoubleOrNull()

        if (selected.isEmpty()) {
            _state.update { it.copy(message = "Gönderilecek bölüm seçilmedi.") }
            return
        }
        if (start == null || start <= 0) {
            _state.update { it.copy(message = "Başlangıç bölüm numarası bir sayı olmalı.") }
            return
        }

        viewModelScope.launch {
            _state.update { it.copy(uploading = true, uploaded = 0, uploadTotal = selected.size, message = null) }

            val problems = mutableListOf<String>()

            selected.forEachIndexed { index, item ->
                val number = start + index
                val result = novels.upload(
                    workId = workId,
                    number = number,
                    chapter = item.chapter,
                    published = state.publish,
                    source = state.source?.wire ?: "text",
                )

                when (result) {
                    is AppResult.Success -> if (result.data.failed.isNotEmpty()) {
                        problems += "Bölüm ${format(number)}: ${result.data.failed.size} görsel yüklenemedi"
                    }
                    is AppResult.Failure -> problems += "Bölüm ${format(number)}: ${result.error.explain()}"
                }

                _state.update { it.copy(uploaded = index + 1) }
            }

            _state.update {
                it.copy(
                    uploading = false,
                    finished = problems.isEmpty(),
                    message = if (problems.isEmpty()) {
                        if (state.publish) "${selected.size} bölüm yüklendi ve yayınlandı."
                        else "${selected.size} bölüm taslak olarak yüklendi. Bölüm listesinden kontrol edip yayınlayabilirsin."
                    } else {
                        problems.joinToString("\n")
                    },
                )
            }
        }
    }

    private fun format(number: Double): String =
        if (number % 1.0 == 0.0) number.toInt().toString() else number.toString()

    private fun displayName(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()
}

/* ── Jikan ───────────────────────────────────────────────────────────── */

@Immutable
data class JikanState(
    val kind: String = KIND_ANIME,
    /**
     * Which source is searched. MangaBaka for manga and novels — Turkish
     * titles, covers, authors — and MyAnimeList for anime, which MangaBaka
     * does not have. The rows keep JikanHitDto's shape either way; `malId`
     * then holds the MangaBaka series id.
     */
    val source: MetadataSource = MetadataSource.MYANIMELIST,
    val query: String = "",
    val loading: Boolean = false,
    val results: List<JikanHitDto> = emptyList(),
    val page: Int = 1,
    val hasNext: Boolean = false,
    val publishOnImport: Boolean = false,
    /** The entry being imported right now. */
    val importing: Long = 0,
    val message: String? = null,
    /** What the last import made, so the screen can offer to open it. */
    val lastImported: Pair<Long, String>? = null,
    val settingsLoaded: Boolean = false,
    val enabled: Boolean = true,
    val baseUrl: String = "",
    val defaultBaseUrl: String = "",
)

@HiltViewModel
class AdminJikanViewModel @Inject constructor(
    private val jikan: JikanRepository,
    private val mangaBaka: com.animeh.app.data.repository.MangaBakaRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(JikanState())
    val state: StateFlow<JikanState> = _state.asStateFlow()

    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            // Administrators only; a moderator's request is refused, and the
            // settings card simply is not drawn.
            val result = jikan.settings()
            if (result is AppResult.Success) {
                _state.update {
                    it.copy(
                        settingsLoaded = true,
                        enabled = result.data.enabled,
                        baseUrl = result.data.baseUrl,
                        defaultBaseUrl = result.data.defaultBaseUrl,
                    )
                }
            }
        }
    }

    fun setKind(kind: String) {
        if (kind == _state.value.kind) return
        // Each shelf opens on its best source: MangaBaka has no anime.
        _state.update { it.copy(kind = kind, source = MetadataSource.forKind(kind).first(), results = emptyList(), page = 1) }
        if (_state.value.query.isNotBlank()) search(1)
    }

    fun setSource(source: MetadataSource) {
        if (source == _state.value.source || source !in MetadataSource.forKind(_state.value.kind)) return
        _state.update { it.copy(source = source, results = emptyList(), page = 1) }
        if (_state.value.query.isNotBlank()) search(1)
    }

    fun setQuery(query: String) {
        _state.update { it.copy(query = query) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(450)
            if (query.isNotBlank()) search(1)
        }
    }

    fun setPublish(value: Boolean) = _state.update { it.copy(publishOnImport = value) }
    fun setBaseUrl(value: String) = _state.update { it.copy(baseUrl = value) }
    fun setEnabled(value: Boolean) = _state.update { it.copy(enabled = value) }
    fun dismissMessage() = _state.update { it.copy(message = null, lastImported = null) }

    fun search(page: Int = 1) {
        val state = _state.value
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val answer = when (state.source) {
                MetadataSource.MYANIMELIST -> jikan.search(state.query.trim(), state.kind, page)
                MetadataSource.MANGABAKA -> when (val r = mangaBaka.search(state.query.trim(), state.kind, page)) {
                    is AppResult.Success -> AppResult.Success(
                        JikanSearchDto(
                            items = r.data.items.map {
                                JikanHitDto(
                                    malId = it.id, title = it.title, posterUrl = it.posterUrl, synopsis = it.synopsis,
                                    type = listOfNotNull(it.type.ifBlank { null }, it.year.takeIf { y -> y > 0 }?.toString(), if (it.adult) "18+" else null).joinToString(" · "),
                                    kind = it.kind, score = it.score, count = it.count, workId = it.workId,
                                )
                            },
                            hasNext = r.data.hasNext,
                            page = r.data.page,
                        )
                    )
                    is AppResult.Failure -> r
                }
            }
            // A search answered after the source or the shelf changed is
            // not this list's.
            if (state.source != _state.value.source || state.kind != _state.value.kind) return@launch
            when (val result = answer) {
                is AppResult.Success -> _state.update {
                    it.copy(
                        loading = false,
                        // One row per entry. MyAnimeList's search pages
                        // overlap, and the novel search merges two of them;
                        // the same entry twice is the same list key twice,
                        // which a lazy list does not survive.
                        results = (if (page > 1) it.results + result.data.items else result.data.items)
                            .distinctBy { hit -> hit.kind to hit.malId },
                        page = page,
                        hasNext = result.data.hasNext,
                    )
                }
                is AppResult.Failure -> _state.update { it.copy(loading = false, message = result.error.explain()) }
            }
        }
    }

    fun loadMore() {
        val state = _state.value
        if (!state.loading && state.hasNext) search(state.page + 1)
    }

    fun import(hit: JikanHitDto) {
        viewModelScope.launch {
            _state.update { it.copy(importing = hit.malId) }

            // For MyAnimeList the id is its anime or manga number, and novels
            // live under manga there, so the shelf the search was on decides.
            val outcome = when (_state.value.source) {
                MetadataSource.MYANIMELIST -> jikan.import(hit.malId, _state.value.kind, _state.value.publishOnImport)
                MetadataSource.MANGABAKA -> mangaBaka.import(hit.malId, _state.value.publishOnImport)
            }
            when (val result = outcome) {
                is AppResult.Success -> {
                    val work = result.data.work
                    _state.update { state ->
                        state.copy(
                            importing = 0,
                            results = state.results.map { if (it.malId == hit.malId) it.copy(workId = work?.id ?: it.workId) else it },
                            message = if (result.data.created) "\"${hit.title}\" eklendi." else "\"${hit.title}\" güncellendi.",
                            lastImported = work?.let { it.id to it.kind },
                        )
                    }
                }
                is AppResult.Failure -> _state.update { it.copy(importing = 0, message = result.error.explain()) }
            }
        }
    }

    fun saveSettings() {
        val state = _state.value
        viewModelScope.launch {
            when (val result = jikan.saveSettings(state.enabled, state.baseUrl.trim())) {
                is AppResult.Success -> _state.update {
                    it.copy(enabled = result.data.enabled, baseUrl = result.data.baseUrl, message = "Jikan ayarları kaydedildi.")
                }
                is AppResult.Failure -> _state.update { it.copy(message = result.error.explain()) }
            }
        }
    }
}

/** Words in a piece of chapter text, for the editor's footer. */
internal fun wordsIn(text: String): Int = NovelMarkup.wordCount(text)
