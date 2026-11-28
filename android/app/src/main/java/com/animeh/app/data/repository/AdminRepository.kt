package com.animeh.app.data.repository

import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import com.animeh.app.data.remote.dto.PageFailureDto
import com.animeh.app.data.remote.dto.UploadLimitsDto
import com.animeh.app.data.remote.dto.SkippedFileDto
import com.animeh.app.core.explain
import com.animeh.app.core.ClientLog
import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.animeh.app.core.AppError
import com.animeh.app.core.AppResult
import com.animeh.app.data.remote.AdminApi
import com.animeh.app.data.remote.ApiErrorMapper
import com.animeh.app.data.remote.dto.*
import com.animeh.app.domain.Episode
import com.animeh.app.domain.KIND_ANIME
import com.animeh.app.domain.Work
import com.animeh.app.domain.toDomain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * Everything the in-app admin panel does.
 *
 * The upload path is the part worth reading. A 1.5 GB episode does not go
 * through WordPress: the server hands back one presigned URL per 32 MB part,
 * the app PUTs each part straight to Backblaze, and the server is told the
 * ETags at the end. That is why an episode can be uploaded from a phone at all
 * — routing it through PHP would hit `upload_max_filesize`, the memory limit
 * and the execution timeout in that order.
 */
@Singleton
class AdminRepository @Inject constructor(
    private val api: AdminApi,
    @Named("base_client") private val uploadClient: OkHttpClient,
    private val contentResolver: ContentResolver,
) {

    suspend fun dashboard(): AppResult<DashboardDto> =
        ApiErrorMapper.call { api.dashboard() }

    /**
     * Every AnimehTok video, newest first.
     *
     * A moderator has to be able to take one down, and there is no other list
     * that shows unpublished ones.
     */
    suspend fun shorts(offset: Int = 0): AppResult<AdminShortListDto> =
        ApiErrorMapper.call { api.adminShorts(offset) }

    suspend fun deleteShort(id: Long): AppResult<Unit> =
        ApiErrorMapper.call({ Unit }) { api.adminDeleteShort(id) }

    suspend fun works(
        search: String = "",
        kind: String = KIND_ANIME,
        page: Int = 1,
    ): AppResult<List<Work>> =
        ApiErrorMapper.call({ dto -> dto.items.map { it.toDomain() } }) {
            api.works(search, kind, page)
        }

    /**
     * One work, by id.
     *
     * The edit form used to search the works list and pick its row out of the
     * first page, which found nothing for a manga and nothing past page one.
     */
    suspend fun work(id: Long): AppResult<Work?> =
        ApiErrorMapper.call({ it.work?.toDomain() }) { api.work(id) }

    /* ── Manga chapters and their pages ──────────────────────────────── */

    suspend fun chapters(workId: Long): AppResult<AdminChaptersDto> =
        ApiErrorMapper.call { api.adminChapters(workId) }

    suspend fun saveChapter(
        workId: Long,
        number: Double,
        title: String,
        chapterId: Long = 0,
        published: Boolean = true,
    ): AppResult<Episode?> =
        ApiErrorMapper.call({ it.chapter?.toDomain() }) {
            api.saveChapter(workId, ChapterSaveRequest(number, chapterId, title, published))
        }

    suspend fun deleteChapter(chapterId: Long): AppResult<Unit> =
        ApiErrorMapper.call({ }) { api.deleteChapter(chapterId) }

    suspend fun chapterPages(chapterId: Long): AppResult<List<PageDto>> =
        ApiErrorMapper.call({ it.pages }) { api.adminChapterPages(chapterId) }

    /**
     * Send a chapter's pages: loose images, zips, or both.
     *
     * In groups the server accepts whole — see [PageBatches] — because PHP
     * silently drops files past `max_file_uploads` and whole requests past
     * `post_max_size`. Every file that is not used, here or on the server,
     * comes back in `skipped` with its reason, and the whole run is written
     * to the device log; the server logs each group under Yönetim → Loglar.
     *
     * @param onProgress groups sent so far, and how many there are.
     */
    suspend fun uploadPages(
        chapterId: Long,
        uris: List<Uri>,
        replace: Boolean = false,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): AppResult<PageUploadDto> {
        if (uris.isEmpty()) return AppResult.Failure(AppError.Message("Dosya seçilmedi."))

        // What the server takes in one request. A server too old to say
        // gets PHP's defaults, which are what bit the first manhwa.
        val limits = (ApiErrorMapper.call { api.uploadLimits() } as? AppResult.Success)?.data
            ?: UploadLimitsDto(maxFileUploads = 20, uploadMaxBytes = 2L * 1024 * 1024, postMaxBytes = 8L * 1024 * 1024)

        val perFile = limits.maxPageBytes.takeIf { it > 0 } ?: Long.MAX_VALUE
        // A margin under post_max_size for the multipart framing and fields.
        val perRequest = if (limits.postMaxBytes > 0) (limits.postMaxBytes * 0.85).toLong() else 0L
        // One file of headroom under max_file_uploads, and never more than
        // fifty pages in one go however generous the server is.
        val perGroup = (limits.maxFileUploads - 1).coerceIn(1, 50)

        val clientSkipped = mutableListOf<SkippedFileDto>()
        val byName = linkedMapOf<String, Uri>()
        val images = mutableListOf<PageBatches.Page>()
        val zips = mutableListOf<PageBatches.Page>()

        withContext(Dispatchers.IO) {
            for (uri in uris) {
                var name = displayName(uri)
                // Two picks with one name are two pages; keep both.
                var copy = 2
                while (byName.containsKey(name)) name = "${name.substringBeforeLast('.')} (${copy++}).${name.substringAfterLast('.', "jpg")}"

                val size = pickedSize(uri)
                when {
                    size == null -> clientSkipped += SkippedFileDto(name, "Dosya telefonda açılamadı (izin ya da silinmiş dosya).")
                    size > perFile -> clientSkipped += SkippedFileDto(
                        name,
                        "%.1f MB; sunucu dosya başına en fazla %s kabul ediyor (upload_max_filesize = %s)."
                            .format(size / 1048576.0, megabytes(perFile), limits.uploadMaxFilesize.ifBlank { "?" }),
                    )
                    else -> {
                        byName[name] = uri
                        val page = PageBatches.Page(name, size)
                        if (name.lowercase().endsWith(".zip")) zips += page else images += page
                    }
                }
            }
        }

        // Pages in reading order, a zip each on its own.
        val groups = PageBatches.split(images, perGroup, perRequest) + zips.map { listOf(it) }

        var written = 0
        var pages = 0
        val failed = mutableListOf<PageFailureDto>()
        val skipped = mutableListOf<SkippedFileDto>()
        var replacePending = replace
        var reported = false

        // Nothing left to send: still tell the server, so the log has it.
        val plan = groups.ifEmpty { listOf(emptyList()) }

        plan.forEachIndexed { index, group ->
            val sent = withContext(Dispatchers.IO) {
                group.mapNotNull { page ->
                    val uri = byName.getValue(page.name)
                    val bytes = runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                    if (bytes == null || bytes.isEmpty()) {
                        clientSkipped += SkippedFileDto(page.name, "Dosya telefonda okunamadı.")
                        null
                    } else {
                        page.name to MultipartBody.Part.createFormData(
                            "file[]",
                            page.name,
                            bytes.toRequestBody(mediaType(contentResolver.getType(uri).orEmpty())),
                        )
                    }
                }
            }
            val parts = sent.map { it.second }

            val fields = buildMap {
                put("replace", replacePending.toString().toPlainPart())
                // What went into this request, so the server can name any
                // file PHP dropped before handing the rest over.
                put("expected", Json.encodeToString(sent.map { it.first }).toPlainPart())
                if (!reported && clientSkipped.isNotEmpty()) {
                    put("client_skipped", Json.encodeToString(clientSkipped.toList()).toPlainPart())
                }
            }

            when (val result = ApiErrorMapper.call { api.uploadPages(chapterId, parts, fields) }) {
                is AppResult.Success -> {
                    written += result.data.written
                    pages = result.data.pages
                    failed += result.data.failed
                    skipped += result.data.skipped
                    if (!reported) reported = true
                    replacePending = false
                }

                is AppResult.Failure -> {
                    // The whole group is lost; each of its pages is named,
                    // with the server's sentence as the reason.
                    val reason = "Bu grup gönderilemedi: " + result.error.explain()
                    group.forEach { skipped += SkippedFileDto(it.name, reason) }
                    if (!reported && clientSkipped.isNotEmpty()) skipped += clientSkipped
                    reported = true
                }
            }

            onProgress(index + 1, plan.size)
        }

        // Anything the server never heard about (it was reported in the first
        // group's fields) is folded in once.
        val all = (skipped + clientSkipped).distinctBy { it.name to it.reason }

        ClientLog.record(
            "Sayfa yükleme raporu",
            buildString {
                append("Bölüm $chapterId · ${uris.size} dosya seçildi, ${groups.size} grupta gönderildi\n")
                append("Yazılan: $written · bölümde şimdi: $pages sayfa\n")
                append("Sunucu sınırları: max_file_uploads=${limits.maxFileUploads}, upload_max_filesize=${limits.uploadMaxFilesize}, post_max_size=${limits.postMaxSize}\n")
                if (all.isEmpty() && failed.isEmpty()) append("Kullanılamayan dosya yok.")
                all.forEach { append("✗ ${it.name}: ${it.reason}\n") }
                failed.forEach { append("✗ ${it.name}: depolama hatası — ${it.message}\n") }
            },
        )

        return AppResult.Success(PageUploadDto(written = written, pages = pages, failed = failed, skipped = all, limits = limits))
    }

    /** A picked file's size as the picker reports it, or null when it cannot be opened. */
    private fun pickedSize(uri: Uri): Long? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        } ?: contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length.takeIf { length -> length >= 0 } }
    }.getOrNull()

    private fun megabytes(bytes: Long): String = "%.0f MB".format(bytes / 1048576.0)

    suspend fun clearChapterPages(chapterId: Long): AppResult<Unit> =
        ApiErrorMapper.call({ }) { api.clearChapterPages(chapterId) }

    /**
     * The file name behind a picked URI.
     *
     * `lastPathSegment` is a document id on modern pickers — `msf:1000000123`
     * — which carries no order at all, so the display name is asked for first
     * and only then is the path fallen back on.
     */
    private fun displayName(uri: Uri): String {
        val queried = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()

        return queried?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "sayfa"
    }

    suspend fun saveWork(request: AdminWorkRequest): AppResult<Work> =
        ApiErrorMapper.call({ it.work?.toDomain() ?: throw IllegalStateException("no work in response") }) {
            val id = request.id
            if (id == null || id == 0L) api.createWork(request) else api.updateWork(id, request)
        }

    suspend fun deleteWork(id: Long): AppResult<Unit> =
        ApiErrorMapper.call({ Unit }) { api.deleteWork(id) }

    suspend fun episodes(workId: Long): AppResult<List<Episode>> =
        ApiErrorMapper.call({ dto -> dto.items.map { it.toDomain() } }) { api.episodes(workId) }

    suspend fun episode(id: Long): AppResult<AdminEpisodeEnvelopeDto> =
        ApiErrorMapper.call { api.episode(id) }

    suspend fun saveEpisode(workId: Long, request: AdminEpisodeRequest): AppResult<Episode> =
        ApiErrorMapper.call({ it.episode?.toDomain() ?: throw IllegalStateException("no episode in response") }) {
            val id = request.id
            if (id == null || id == 0L) api.createEpisode(workId, request) else api.updateEpisode(id, request)
        }

    suspend fun deleteEpisode(id: Long): AppResult<Unit> =
        ApiErrorMapper.call({ Unit }) { api.deleteEpisode(id) }

    suspend fun sources(episodeId: Long): AppResult<List<AdminSourceDto>> =
        ApiErrorMapper.call({ it.items }) { api.sources(episodeId) }

    /** Attach a source; for a subtitle, what became of the fonts it needs. */
    suspend fun saveSource(episodeId: Long, request: AdminSourceRequest): AppResult<SubtitleFontReportDto?> =
        ApiErrorMapper.call({ it.fonts }) { api.createSource(episodeId, request) }

    suspend fun deleteSource(id: Long): AppResult<Unit> =
        ApiErrorMapper.call({ Unit }) { api.deleteSource(id) }

    /** Every vocabulary value the catalog uses, with its label if it has one. */
    suspend fun terms(): AppResult<List<AdminTermDto>> =
        ApiErrorMapper.call({ it.items }) { api.terms() }

    /** Set a label, or clear it by passing an empty one. */
    suspend fun saveTerm(kind: String, source: String, display: String): AppResult<Unit> =
        ApiErrorMapper.call({ Unit }) {
            api.saveTerm(AdminTermRequest(kind, source, display.trim()))
        }

    suspend fun tenraiSearch(query: String, page: Int = 1): AppResult<List<TenraiSearchResultDto>> =
        ApiErrorMapper.call({ it.items }) { api.tenraiSearch(query, page) }

    suspend fun tenraiImport(
        tenraiId: Long,
        importEpisodes: Boolean = true,
        publish: Boolean = false,
    ): AppResult<TenraiImportResultDto> =
        ApiErrorMapper.call { api.tenraiImport(TenraiImportRequest(tenraiId, importEpisodes, publish)) }

    suspend fun users(search: String = "", page: Int = 1): AppResult<AdminUserListDto> =
        ApiErrorMapper.call { api.users(search, page) }

    // -- TMDB ---------------------------------------------------------------

    suspend fun tmdbSettings(): AppResult<TmdbSettingsDto> =
        ApiErrorMapper.call({ it.tmdb }) { api.tmdbSettings() }

    suspend fun saveTmdbSettings(
        key: String,
        language: String,
        enabled: Boolean,
    ): AppResult<TmdbSettingsDto> =
        ApiErrorMapper.call({ it.tmdb }) {
            api.saveTmdbSettings(TmdbSettingsRequest(key.trim(), language.trim(), enabled))
        }

    suspend fun tmdbSearch(query: String, year: Int = 0): AppResult<List<TmdbSearchResultDto>> =
        ApiErrorMapper.call({ it.items }) { api.tmdbSearch(query, year) }

    /**
     * Bring a show over from TMDB, with its episodes.
     *
     * The counterpart of [tenraiImport]: TMDB is a source in its own right,
     * not only a way to fill gaps in a title imported from elsewhere.
     */
    suspend fun tmdbImport(
        tmdbId: Long,
        importEpisodes: Boolean = true,
        publish: Boolean = false,
    ): AppResult<TmdbImportResultDto> =
        ApiErrorMapper.call { api.tmdbImport(TmdbImportRequest(tmdbId, importEpisodes, publish)) }

    /**
     * Fill a work's artwork from TMDB.
     *
     * [tmdbId] zero asks the server to find the show by title; it refuses
     * rather than guessing when nothing matches, which is why the screen also
     * offers a search.
     */
    suspend fun tmdbArtwork(
        workId: Long,
        tmdbId: Long = 0,
        episodes: Boolean = true,
        overwrite: Boolean = false,
    ): AppResult<TmdbArtworkResultDto> =
        ApiErrorMapper.call {
            api.tmdbArtwork(TmdbArtworkRequest(workId, tmdbId, episodes, true, overwrite))
        }

    // -- Moderation ---------------------------------------------------------

    suspend fun reports(status: String = "open"): AppResult<ReportListDto> =
        ApiErrorMapper.call { api.reports(status) }

    suspend fun handleReport(reportId: Long, action: String): AppResult<Int> =
        ApiErrorMapper.call({ it.open }) { api.handleReport(reportId, ReportActionRequest(action)) }

    /** [days] zero is permanent; anything else is a suspension of that length. */
    suspend fun banUser(
        userId: Long,
        reason: String,
        days: Int,
        note: String = "",
    ): AppResult<UserDto> =
        ApiErrorMapper.call({ it.user }) { api.banUser(userId, BanRequest(reason, note, days)) }

    suspend fun liftBan(userId: Long): AppResult<UserDto> =
        ApiErrorMapper.call({ it.user }) { api.liftBan(userId) }

    suspend fun moderators(): AppResult<List<UserDto>> =
        ApiErrorMapper.call({ it.items }) { api.moderators() }

    suspend fun addModerator(email: String): AppResult<UserDto> =
        ApiErrorMapper.call({ it.user }) { api.addModerator(ModeratorRequest(email.trim())) }

    suspend fun removeModerator(userId: Long): AppResult<Unit> =
        ApiErrorMapper.call({ Unit }) { api.removeModerator(userId) }

    // -- Where clients connect ----------------------------------------------

    suspend fun clientConfig(): AppResult<AdminClientConfigDto> =
        ApiErrorMapper.call { api.clientConfig() }

    suspend fun saveClientConfig(
        apiBase: String,
        registrationOpen: Boolean,
    ): AppResult<AdminClientConfigDto> =
        ApiErrorMapper.call {
            api.saveClientConfig(AdminClientConfigRequest(apiBase.trim(), registrationOpen))
        }

    suspend fun announcements(): AppResult<List<AdminAnnouncementDto>> =
        ApiErrorMapper.call({ it.items }) { api.announcements() }

    suspend fun saveAnnouncement(announcement: AdminAnnouncementDto): AppResult<Unit> =
        ApiErrorMapper.call({ Unit }) { api.saveAnnouncement(announcement) }

    suspend fun deleteAnnouncement(id: Long): AppResult<Unit> =
        ApiErrorMapper.call({ Unit }) { api.deleteAnnouncement(id) }

    suspend fun logs(level: String = "", search: String = "", page: Int = 1): AppResult<LogListDto> =
        ApiErrorMapper.call { api.logs(level, search, page) }

    suspend fun clearLogs(): AppResult<Unit> =
        ApiErrorMapper.call({ Unit }) { api.clearLogs() }

    /** The library and what is still missing from it, in one call. */
    suspend fun fonts(): AppResult<AdminFontListDto> =
        ApiErrorMapper.call { api.fonts() }

    suspend fun deleteFont(id: Long): AppResult<Unit> =
        ApiErrorMapper.call({ Unit }) { api.deleteFont(id) }

    /** Look every missing family up on Google Fonts and Font Squirrel. */
    suspend fun fetchWantedFonts(): AppResult<FontFetchResultDto> =
        ApiErrorMapper.call({ it }) { api.fetchWantedFonts() }

    suspend fun testStorage(): AppResult<StorageTestResultDto> =
        ApiErrorMapper.call({ it.result }) { api.testStorage() }

    /**
     * Upload a file straight to storage in parts.
     *
     * @param onProgress fraction 0f..1f, called on the caller's dispatcher.
     * @return the object key, which is then attached to an episode as a source.
     */
    suspend fun uploadFile(
        uri: Uri,
        animeTitle: String,
        animeId: Long,
        season: Int,
        episode: Int,
        filename: String,
        contentType: String,
        onProgress: (Float) -> Unit = {},
    ): AppResult<String> = withContext(Dispatchers.IO) {
        val size = fileSize(uri)
            ?: return@withContext AppResult.Failure(AppError.Storage("dosya boyutu okunamadı"))

        val begin = ApiErrorMapper.call({ it.upload }) {
            api.beginUpload(
                UploadBeginRequest(
                    animeTitle = animeTitle,
                    animeId = animeId,
                    season = season,
                    episode = episode,
                    filename = filename,
                    size = size,
                    contentType = contentType,
                )
            )
        }

        val plan = when (begin) {
            is AppResult.Success -> begin.data
            is AppResult.Failure -> return@withContext begin
        }

        // A plan with nothing to upload is not something to proceed with: the
        // parts would never be sent and the server would be asked to complete
        // an upload of nothing. Said plainly here rather than as a confusing
        // refusal from the completion call.
        if (plan.parts.isEmpty() || plan.uploadId.isBlank() || plan.key.isBlank()) {
            return@withContext AppResult.Failure(
                AppError.Storage("sunucu geçerli bir yükleme planı vermedi")
            )
        }

        val etags = mutableListOf<UploadedPartDto>()

        try {
            contentResolver.openInputStream(uri).use { stream ->
                if (stream == null) {
                    return@withContext AppResult.Failure(AppError.Storage("dosya açılamadı"))
                }

                plan.parts.forEachIndexed { index, part ->
                    val chunk = stream.readChunk(plan.partSize.toInt())
                    if (chunk.isEmpty()) return@forEachIndexed

                    val response = uploadClient.newCall(
                        Request.Builder()
                            .url(part.url)
                            .put(chunk.toRequestBody(mediaType(contentType)))
                            .build()
                    ).execute()

                    response.use {
                        if (!it.isSuccessful) {
                            throw UploadFailed("parça ${part.partNumber}: HTTP ${it.code}")
                        }

                        // S3 returns the part's ETag in a header; the complete
                        // call is rejected without every one of them.
                        val etag = it.header("ETag")
                            ?: throw UploadFailed("parça ${part.partNumber}: ETag yok")

                        etags += UploadedPartDto(part.partNumber, etag.trim('"'))
                    }

                    onProgress((index + 1).toFloat() / plan.parts.size)
                }
            }
        } catch (error: Exception) {
            // Abandoned parts are billed as storage until they are cleaned up,
            // so a failed upload tells the server to drop them.
            ApiErrorMapper.call({ Unit }) {
                api.abortUpload(mapOf("key" to plan.key, "upload_id" to plan.uploadId))
            }

            return@withContext AppResult.Failure(
                AppError.Storage(error.message ?: "yükleme başarısız")
            )
        }

        val completed = ApiErrorMapper.call({ it.upload }) {
            api.completeUpload(UploadCompleteRequest(plan.key, plan.uploadId, etags))
        }

        when (completed) {
            is AppResult.Success -> AppResult.Success(completed.data.key.ifBlank { plan.key })
            is AppResult.Failure -> completed
        }
    }

    /* ── Frames and points ───────────────────────────────────────────── */

    suspend fun frames(): AppResult<List<FrameDto>> =
        ApiErrorMapper.call({ it.frames }) { api.adminFrames() }

    /**
     * Add a frame to the shop.
     *
     * Read whole rather than streamed: the server refuses anything over three
     * megabytes, which is a size a phone can hold, and multipart needs a
     * length the content resolver does not always know for a stream.
     */
    suspend fun uploadFrames(
        uris: List<Uri>,
        name: String,
        price: Int,
        rarity: String,
    ): AppResult<List<FrameDto>> {
        if (uris.isEmpty()) return AppResult.Failure(AppError.Message("Dosya seçilmedi."))

        val parts = withContext(Dispatchers.IO) {
            uris.mapNotNull { uri ->
                val bytes = runCatching {
                    contentResolver.openInputStream(uri)?.use { it.readBytes() }
                }.getOrNull()

                if (bytes == null || bytes.isEmpty()) {
                    null
                } else {
                    MultipartBody.Part.createFormData(
                        // The repeated form name is what makes this one
                        // request instead of forty: PHP collects `file[]`
                        // into a single upload field.
                        "file[]",
                        uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "frame",
                        bytes.toRequestBody(mediaType(contentResolver.getType(uri).orEmpty())),
                    )
                }
            }
        }

        if (parts.isEmpty()) return AppResult.Failure(AppError.Message("Dosyalar okunamadı."))

        val fields = mapOf(
            // Only meaningful for a single file; the server ignores it for a
            // batch and names each frame from its own filename.
            "name" to name.toPlainPart(),
            "price" to price.toString().toPlainPart(),
            "rarity" to rarity.toPlainPart(),
        )

        return ApiErrorMapper.call({ it.frames.ifEmpty { listOf(it.frame) } }) {
            api.uploadFrames(parts, fields)
        }
    }

    suspend fun updateFrame(
        id: Long,
        name: String,
        price: Int,
        rarity: String,
        published: Boolean,
    ): AppResult<FrameDto> =
        ApiErrorMapper.call({ it.frame }) {
            api.updateFrame(id, FrameUpdateRequest(name, price, rarity, published = published))
        }

    suspend fun deleteFrame(id: Long): AppResult<Unit> =
        ApiErrorMapper.call({ }) { api.deleteFrame(id) }

    /* ── Custom emojis ───────────────────────────────────────────────── */

    suspend fun emojis(): AppResult<List<EmojiDto>> =
        ApiErrorMapper.call({ it.emojis }) { api.adminEmojis() }

    /**
     * Add emojis. One file may carry a typed name; a batch is named from
     * the file names. Returns what was added and the failures, by file.
     */
    suspend fun uploadEmojis(uris: List<Uri>, name: String): AppResult<EmojiUploadDto> {
        if (uris.isEmpty()) return AppResult.Failure(AppError.Message("Dosya seçilmedi."))

        val parts = withContext(Dispatchers.IO) {
            uris.mapNotNull { uri ->
                val bytes = runCatching {
                    contentResolver.openInputStream(uri)?.use { it.readBytes() }
                }.getOrNull()

                if (bytes == null || bytes.isEmpty()) {
                    null
                } else {
                    MultipartBody.Part.createFormData(
                        "file[]",
                        // The file's own name, "gulen_kedi.gif": a batch is
                        // named after it.
                        displayName(uri).ifBlank { "emoji" },
                        bytes.toRequestBody(mediaType(contentResolver.getType(uri).orEmpty())),
                    )
                }
            }
        }

        if (parts.isEmpty()) return AppResult.Failure(AppError.Message("Dosyalar okunamadı."))

        return ApiErrorMapper.call {
            api.uploadEmojis(parts, mapOf("name" to name.toPlainPart()))
        }
    }

    suspend fun renameEmoji(id: Long, name: String): AppResult<EmojiDto> =
        ApiErrorMapper.call({ it.emoji }) { api.renameEmoji(id, EmojiRenameRequest(name)) }

    suspend fun deleteEmoji(id: Long): AppResult<Unit> =
        ApiErrorMapper.call({ }) { api.deleteEmoji(id) }

    /** A negative [amount] takes points back; the ledger keeps both rows. */
    suspend fun grantPoints(userId: Long, amount: Int, note: String): AppResult<Int> =
        ApiErrorMapper.call({ it.balance }) {
            api.grantPoints(userId, GrantPointsRequest(amount, note))
        }

    /* ── Manga ───────────────────────────────────────────────────────── */

    suspend fun mangaBridge(): AppResult<MangaBridgeDto> =
        ApiErrorMapper.call { api.mangaBridge() }

    suspend fun saveMangaBridge(url: String, key: String, test: Boolean = true): AppResult<MangaBridgeDto> =
        ApiErrorMapper.call { api.saveMangaBridge(BridgeSaveRequest(url, key, test)) }

    /** One batch. Zero continues from wherever the last call stopped. */
    suspend fun syncManga(page: Int = 0, reset: Boolean = false): AppResult<MangaSyncResultDto> =
        ApiErrorMapper.call { api.syncManga(MangaSyncRequest(page, reset)) }

    suspend fun mirrorManga(): AppResult<MirrorResultDto> =
        ApiErrorMapper.call { api.mirrorManga() }

    suspend fun searchManga(query: String, source: String): AppResult<List<MangaSearchItemDto>> =
        ApiErrorMapper.call({ it.items }) { api.searchManga(query, source) }

    suspend fun importManga(id: Long, source: String): AppResult<MangaImportResultDto> =
        ApiErrorMapper.call { api.importManga(MangaImportRequest(id, source)) }

    suspend fun gallerySource(): AppResult<GallerySourceDto> =
        ApiErrorMapper.call { api.gallerySource() }

    suspend fun saveGallerySource(enabled: Boolean, key: String): AppResult<GallerySourceDto> =
        ApiErrorMapper.call { api.saveGallerySource(GallerySourceRequest(enabled, key)) }

    private fun String.toPlainPart() = toRequestBody("text/plain".toMediaTypeOrNull())

    private fun fileSize(uri: Uri): Long? =
        contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length.takeIf { l -> l > 0 } }

    /** Read exactly [size] bytes, or fewer at the end of the stream. */
    private fun InputStream.readChunk(size: Int): ByteArray {
        val buffer = ByteArray(size)
        var read = 0
        while (read < size) {
            val count = read(buffer, read, size - read)
            if (count <= 0) break
            read += count
        }
        return if (read == size) buffer else buffer.copyOf(read)
    }

    /** A Content-Type storage will accept, whatever the picker reported. */
    private fun mediaType(value: String) =
        value.toMediaTypeOrNull() ?: "application/octet-stream".toMediaTypeOrNull()

    private class UploadFailed(message: String) : Exception(message)
}
