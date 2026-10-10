package com.animeh.app.data.repository

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import com.animeh.app.core.AppError
import com.animeh.app.core.AppResult
import com.animeh.app.data.remote.AdminApi
import com.animeh.app.data.remote.ApiErrorMapper
import com.animeh.app.data.remote.UserApi
import com.animeh.app.data.remote.dto.AdminChaptersDto
import com.animeh.app.data.remote.dto.AdminNovelChapterDto
import com.animeh.app.data.remote.dto.ChapterTextDto
import com.animeh.app.data.remote.dto.NovelChapterRequest
import com.animeh.app.data.remote.dto.NovelChapterSaveDto
import com.animeh.app.data.remote.dto.NovelImageUploadDto
import com.animeh.app.data.remote.dto.NovelPublishRequest
import com.animeh.app.novel.ImportedChapter
import com.animeh.app.novel.PdfImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Novels: reading a chapter, and writing one.
 *
 * Like [MangaRepository], thin: a novel is a work and a chapter is an
 * episode, so browsing, favourites and history go through the repositories
 * that already handle those. What is here is the text, its pictures, and the
 * translation of "how far through the chapter" into the seconds the history
 * table counts.
 */
@Singleton
class NovelRepository @Inject constructor(
    private val userApi: UserApi,
    private val adminApi: AdminApi,
    private val library: LibraryRepository,
    private val contentResolver: ContentResolver,
) {

    suspend fun chapter(chapterId: Long): AppResult<ChapterTextDto> =
        ApiErrorMapper.call { userApi.chapterText(chapterId) }

    /**
     * Record how far into a chapter somebody has read.
     *
     * A novel chapter's length is its estimated reading time, which the
     * server worked out from the text; the reader reports its position as
     * the same share of that. The server also measures completion against
     * its own figure, so a client that sent a different length would not
     * change the answer.
     *
     * @param fraction how far the reader is, 0..1.
     * @param furthest the furthest point reached, 0..1 — what counts.
     */
    suspend fun reportProgress(
        workId: Long,
        chapterId: Long,
        readingSeconds: Int,
        fraction: Float,
        furthest: Float,
    ) {
        if (chapterId <= 0 || readingSeconds <= 0) return

        library.recordProgress(
            episodeId = chapterId,
            workId = workId,
            positionSeconds = (fraction.coerceIn(0f, 1f) * readingSeconds).roundToInt(),
            durationSeconds = readingSeconds,
            watchedSeconds = (furthest.coerceIn(0f, 1f) * readingSeconds).roundToInt(),
        )
    }

    /* ── Admin ───────────────────────────────────────────────────────── */

    suspend fun adminChapters(workId: Long): AppResult<AdminChaptersDto> =
        ApiErrorMapper.call { adminApi.adminNovelChapters(workId) }

    suspend fun adminChapter(chapterId: Long): AppResult<AdminNovelChapterDto> =
        ApiErrorMapper.call { adminApi.adminNovelChapter(chapterId) }

    suspend fun save(workId: Long, request: NovelChapterRequest): AppResult<NovelChapterSaveDto> =
        ApiErrorMapper.call { adminApi.saveNovelChapter(workId, request) }

    suspend fun setPublished(chapterId: Long, published: Boolean): AppResult<NovelChapterSaveDto> =
        ApiErrorMapper.call { adminApi.publishNovelChapter(chapterId, NovelPublishRequest(published)) }

    suspend fun delete(chapterId: Long): AppResult<Unit> =
        ApiErrorMapper.call({ }) { adminApi.deleteNovelChapter(chapterId) }

    /**
     * Send one imported chapter: its text, and every picture it names.
     *
     * Pictures are shrunk on the way: an EPUB's plates are often full-size
     * PNGs of several megabytes, and a chapter with a dozen of them would
     * exceed what most hosts accept in one request.
     */
    suspend fun upload(
        workId: Long,
        number: Double,
        chapter: ImportedChapter,
        published: Boolean,
        source: String,
    ): AppResult<NovelChapterSaveDto> {
        val parts = withContext(Dispatchers.Default) {
            chapter.images.map { (name, bytes) ->
                val small = shrink(bytes)
                MultipartBody.Part.createFormData(
                    "images[]",
                    name,
                    small.toRequestBody("image/*".toMediaTypeOrNull()),
                )
            }
        }

        val fields = mapOf(
            "number" to number.toString().toPlainPart(),
            "title" to chapter.title.toPlainPart(),
            "body" to chapter.body.toPlainPart(),
            "published" to published.toString().toPlainPart(),
            "source" to source.toPlainPart(),
        )

        return ApiErrorMapper.call { adminApi.importNovelChapter(workId, parts, fields) }
    }

    /** A picture from the gallery, for the editor. */
    suspend fun uploadImage(chapterId: Long, uri: Uri): AppResult<NovelImageUploadDto> {
        val bytes = withContext(Dispatchers.IO) {
            runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        } ?: return AppResult.Failure(AppError.Message("Görsel okunamadı."))

        val small = withContext(Dispatchers.Default) { shrink(bytes) }
        val part = MultipartBody.Part.createFormData(
            "file",
            "gorsel.jpg",
            small.toRequestBody("image/jpeg".toMediaTypeOrNull()),
        )

        return ApiErrorMapper.call { adminApi.uploadNovelImage(chapterId, part) }
    }

    /**
     * A picture no wider than [PdfImporter.MAX_IMAGE_WIDTH] and, if it was
     * large, re-encoded as JPEG. Small ones go as they are — a GIF stays a
     * GIF — and anything that will not decode is sent untouched for the
     * server to judge.
     */
    private fun shrink(bytes: ByteArray): ByteArray {
        if (bytes.size < SMALL_BYTES) return bytes

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return bytes

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= PdfImporter.MAX_IMAGE_WIDTH) sample *= 2

        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return bytes

        return PdfImporter.jpeg(bitmap)
    }

    private fun String.toPlainPart() = toRequestBody("text/plain; charset=utf-8".toMediaTypeOrNull())

    private companion object {
        /** Below this a picture is sent as it is. */
        const val SMALL_BYTES = 350 * 1024
    }
}
