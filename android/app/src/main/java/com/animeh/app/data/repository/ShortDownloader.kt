package com.animeh.app.data.repository

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/**
 * İndirme adresini veren uç. `GET /shorts/{id}/download` sözleşmesi henüz
 * yok; gelince `ShortsRepository` bunu sağlar (10 dk geçerli imzalı adres).
 * `allow_download=0` ise sunucu 403 `DOWNLOAD_OFF` döner — gerçekleme bunu
 * istisna olarak fırlatmalı.
 */
interface ShortDownloadUrls {
    suspend fun downloadUrl(id: Long): String
}

/** Cihazdaki dosya adı: `animeh-<slug>.mp4`; `/`, `\` ve denetim karakterleri temizlenir. */
fun fileNameFor(slug: String): String {
    val clean = slug
        .replace('/', '-')
        .replace('\\', '-')
        .filterNot { it.isISOControl() || it == ':' || it == '*' || it == '?' || it == '"' || it == '<' || it == '>' || it == '|' }
        .trim()
        .trim('.')
        .take(120)
        .ifEmpty { "video" }
    return "animeh-$clean.mp4"
}

/** Galerideki klasör (Movies/Animeh). */
const val SHORT_DOWNLOAD_DIR = "Animeh"

/** İndirilecek en büyük dosya: video sınırı 300 MB, biraz pay. */
const val SHORT_DOWNLOAD_MAX_BYTES = 320L * 1024 * 1024

/**
 * Videoyu sunucudaki dosyasıyla birebir galeriye kaydeder (yeniden kodlama
 * yok, filigran yok). Android 10+ MediaStore'a `IS_PENDING` ile akış hâlinde;
 * Android 7–9'da genel Movies/Animeh klasörüne yazar ve medya tarayıcısına
 * bildirir — bunun için `WRITE_EXTERNAL_STORAGE` (maxSdkVersion 28) izni
 * çağıran tarafından alınmış olmalı.
 */
@Singleton
class ShortDownloader @Inject constructor(
    @ApplicationContext private val context: Context,
    @Named("base_client") baseClient: OkHttpClient,
) {
    // Önbelleksiz: 300 MB'lık bir dosya HTTP önbelleğini silip süpürmesin.
    private val client: OkHttpClient = baseClient.newBuilder().cache(null).build()

    /**
     * İmzalı [url] adresindeki videoyu indirip galeriye kaydeder; [onProgress] 0..1
     * (boyut bilinmiyorsa çağrılmaz). Başarıda galerideki adres döner. Hata/iptalde
     * yarım dosya silinir.
     */
    suspend fun save(
        url: String,
        slug: String,
        onProgress: (Float) -> Unit = {},
    ): Result<Uri> = withContext(Dispatchers.IO) {
        try {
            val name = fileNameFor(slug)
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveScoped(url, name, onProgress)
            } else {
                saveLegacy(url, name, onProgress)
            }
            Result.success(uri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * [id] videosunun imzalı adresini [urls] üzerinden alıp galeriye kaydeder.
     */
    suspend fun save(
        id: Long,
        slug: String,
        urls: ShortDownloadUrls,
        onProgress: (Float) -> Unit = {},
    ): Result<Uri> = withContext(Dispatchers.IO) {
        try {
            val url = urls.downloadUrl(id)
            save(url, slug, onProgress)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun saveScoped(url: String, name: String, onProgress: (Float) -> Unit): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$SHORT_DOWNLOAD_DIR")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val item = resolver.insert(collection, values) ?: throw IOException("MediaStore insert failed")
        try {
            val out = resolver.openOutputStream(item) ?: throw IOException("MediaStore stream unavailable")
            out.use { download(url, it, onProgress) }
            resolver.update(item, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            return item
        } catch (e: Throwable) {
            runCatching { resolver.delete(item, null, null) }
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun saveLegacy(url: String, name: String, onProgress: (Float) -> Unit): Uri {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), SHORT_DOWNLOAD_DIR)
        if (!dir.exists() && !dir.mkdirs()) throw IOException("Cannot create ${dir.path}")
        val target = uniqueFile(dir, name)
        val partial = File(dir, target.name + ".part")
        try {
            partial.outputStream().use { download(url, it, onProgress) }
            if (!partial.renameTo(target)) throw IOException("Rename failed")
        } catch (e: Throwable) {
            partial.delete()
            throw e
        }
        MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf("video/mp4"), null)
        return Uri.fromFile(target)
    }

    private suspend fun download(url: String, out: OutputStream, onProgress: (Float) -> Unit) {
        val request = Request.Builder().url(url).get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("Empty body")
            val total = body.contentLength()
            if (total > SHORT_DOWNLOAD_MAX_BYTES) throw IOException("File too large")
            copyWithProgress(body.byteStream(), out, total, onProgress)
        }
    }

    private suspend fun copyWithProgress(input: InputStream, out: OutputStream, total: Long, onProgress: (Float) -> Unit) {
        val buffer = ByteArray(64 * 1024)
        var copied = 0L
        var lastReported = -1
        while (true) {
            coroutineContext.ensureActive()
            val read = input.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            copied += read
            if (copied > SHORT_DOWNLOAD_MAX_BYTES) throw IOException("File too large")
            if (total > 0) {
                val percent = (copied * 100 / total).toInt()
                if (percent != lastReported) {
                    lastReported = percent
                    onProgress((copied.toFloat() / total).coerceIn(0f, 1f))
                }
            }
        }
        out.flush()
    }

    private fun uniqueFile(dir: File, name: String): File {
        val first = File(dir, name)
        if (!first.exists()) return first
        val base = name.removeSuffix(".mp4")
        for (n in 1..999) {
            val candidate = File(dir, "$base ($n).mp4")
            if (!candidate.exists()) return candidate
        }
        return File(dir, "$base-${System.currentTimeMillis()}.mp4")
    }
}
