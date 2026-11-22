package com.animeh.app.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import coil.imageLoader
import com.animeh.app.core.ClientLog
import com.animeh.app.data.remote.ResilientDns
import com.animeh.app.ui.theme.SurfaceCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * A page drawn as horizontal slices — for images too tall for one bitmap.
 *
 * The file is the one Coil has just downloaded (its disk cache keeps the
 * bytes even when decoding failed), or fetched again if the cache has let it
 * go. Each slice is decoded with [BitmapRegionDecoder] into a software
 * RGB_565 bitmap: no texture limit applies, and half the memory of ARGB for
 * a picture with no transparency — a 720×21815 page is about 31 MB.
 *
 * @param onFailed called when the file cannot be read or decoded at all,
 *   so the caller moves on to the next address.
 */
@Composable
fun TiledPage(
    url: String,
    label: String,
    modifier: Modifier = Modifier,
    onFailed: (Throwable) -> Unit,
) {
    val context = LocalContext.current

    val screenWidth = context.resources.displayMetrics.widthPixels
    val source by produceState<Result<Source>?>(null, url) {
        value = withContext(Dispatchers.IO) { runCatching { Source.open(context, url, screenWidth) } }
    }

    val current = source
    when {
        current == null -> Box(modifier.fillMaxWidth().aspectRatio(2f / 3f), Alignment.Center) {
            CircularProgressIndicator()
        }

        current.isFailure -> LaunchedEffect(current) { onFailed(current.exceptionOrNull()!!) }

        else -> {
            val opened = current.getOrThrow()
            DisposableEffect(opened) { onDispose { opened.close() } }

            BoxWithConstraints(modifier.fillMaxWidth()) {
                val targetWidth = with(LocalDensity.current) { maxWidth.toPx().toInt() }
                val plan = TilePlan.plan(opened.width, opened.height, targetWidth)

                LaunchedEffect(plan) {
                    ClientLog.record(
                        "Uzun sayfa dilimlerle çizildi",
                        "$label · ${plan.width}×${plan.height} px · ${plan.tiles.size} dilim · örnekleme 1/${plan.sampleSize} · ${opened.method}",
                    )
                }

                Column(Modifier.fillMaxWidth()) {
                    plan.tiles.forEach { tile ->
                        Slice(opened, plan, tile, onFailed)
                    }
                }
            }
        }
    }
}

@Composable
private fun Slice(source: Source, plan: TilePlan.Plan, tile: TilePlan.Tile, onFailed: (Throwable) -> Unit) {
    val ratio = plan.width.toFloat() / tile.height

    val bitmap by produceState<ImageBitmap?>(null, source, tile, plan.sampleSize) {
        value = withContext(Dispatchers.IO) {
            runCatching { source.decode(Rect(0, tile.top, plan.width, tile.bottom), plan.sampleSize) }
                .onFailure { onFailed(it) }
                .getOrNull()
                ?.asImageBitmap()
        }
    }

    val image = bitmap
    if (image == null) {
        Box(Modifier.fillMaxWidth().aspectRatio(ratio).background(SurfaceCard.copy(alpha = 0.35f)))
    } else {
        Image(
            bitmap = image,
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth().aspectRatio(ratio),
        )
    }
}

/**
 * A cached copy of the page that hands out slices.
 *
 * [BitmapRegionDecoder] first: it reads only the rows a slice needs. Should
 * a device not manage that, the page is decoded once in software — RGB_565,
 * no texture limit applies — and slices are cut from it.
 */
internal class Source private constructor(
    private val decoder: BitmapRegionDecoder?,
    private val whole: Bitmap?,
    private val wholeSample: Int,
    val width: Int,
    val height: Int,
) {

    private val lock = Mutex()

    /** Which way this page is being read, for the log. */
    val method: String get() = if (decoder != null) "BitmapRegionDecoder" else "yazılımsal çözüm + kesme"

    suspend fun decode(rect: Rect, sampleSize: Int): Bitmap = lock.withLock {
        if (decoder != null) {
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            return@withLock decoder.decodeRegion(rect, options) ?: throw IOException("Dilim çözülemedi: $rect")
        }

        val full = whole ?: throw IOException("Görsel kapatıldı")
        val top = rect.top / wholeSample
        val bottom = minOf(full.height, rect.bottom / wholeSample)
        Bitmap.createBitmap(full, 0, top, full.width, (bottom - top).coerceAtLeast(1))
    }

    fun close() {
        decoder?.recycle()
        whole?.recycle()
    }

    companion object {
        private val client by lazy { OkHttpClient.Builder().dns(ResilientDns.shared).build() }

        /** Open the page from Coil's disk cache, or download it again. */
        fun open(context: Context, url: String, targetWidth: Int = 0): Source {
            val file = cachedCopy(context, url)

            val decoder = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    BitmapRegionDecoder.newInstance(file.absolutePath)
                } else {
                    @Suppress("DEPRECATION")
                    BitmapRegionDecoder.newInstance(file.absolutePath, false)
                }
            }.getOrNull()

            if (decoder != null && decoder.width > 0 && decoder.height > 0) {
                return Source(decoder, null, 1, decoder.width, decoder.height)
            }
            decoder?.recycle()

            // The second way: the whole page, in software.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                throw IOException("Görsel okunamadı: ${file.length()} bayt, tür ${bounds.outMimeType ?: "bilinmiyor"}")
            }

            val sample = TilePlan.plan(bounds.outWidth, bounds.outHeight, targetWidth).sampleSize
            val whole = BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                },
            ) ?: throw IOException("Görsel çözülemedi (${bounds.outWidth}×${bounds.outHeight})")

            return Source(null, whole, sample, bounds.outWidth, bounds.outHeight)
        }

        private fun cachedCopy(context: Context, url: String): File {
            val dir = File(context.cacheDir, "tall-pages").apply { mkdirs() }
            val key = url.substringBefore("#retry").let { if (it.contains("X-Amz-Signature")) it.substringBefore('?') else it }
            val target = File(dir, sha1(key) + ".img")
            if (target.length() > 0) return target

            // The bytes Coil fetched a moment ago, under the key it used.
            context.imageLoader.diskCache?.openSnapshot(key)?.use { snapshot ->
                snapshot.data.toFile().copyTo(target, overwrite = true)
                return target
            }

            client.newCall(Request.Builder().url(url.substringBefore("#retry")).build()).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val body = response.body ?: throw IOException("Boş yanıt")
                target.outputStream().use { out -> body.byteStream().copyTo(out) }
            }

            // Keep the folder from growing without bound: the newest twenty.
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(20)?.forEach { it.delete() }

            return target
        }

        private fun sha1(text: String): String =
            MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
