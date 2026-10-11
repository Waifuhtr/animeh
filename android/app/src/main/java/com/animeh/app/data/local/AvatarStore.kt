package com.animeh.app.data.local

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The signed-in person's own profile picture, kept on this phone.
 *
 * The image cache is not enough for this one picture. Its address is a signed
 * link that expires, the copy saved with the session goes stale, and the cache
 * lives in a folder Android may empty whenever it likes — so after a while
 * the profile opened on a black circle until a fresh address had been fetched
 * and downloaded. Kept in the app's own files instead, the picture is there
 * the moment the screen is, offline too, and only replaced when the account
 * gets a different one.
 *
 * One file per account and nothing else: the next person to sign in on this
 * phone gets their own, and signing out removes it with the rest of the
 * account's local data (see [LocalAccountData.wipe]).
 */
@Singleton
class AvatarStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val folder: File get() = File(context.filesDir, FOLDER)

    /** Bumped whenever a file is written, so a screen showing it redraws. */
    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version.asStateFlow()

    /** The saved picture for [userId], or null when there is none yet. */
    fun file(userId: Long): File? =
        File(folder, "$userId.img").takeIf { it.isFile && it.length() > 0 }

    /** Keep the bytes just uploaded: it is the same picture the server now has. */
    suspend fun save(userId: Long, bytes: ByteArray, url: String) = withContext(Dispatchers.IO) {
        write(userId, bytes, keyOf(url))
    }

    /**
     * Make sure the saved picture is the one at [url].
     *
     * Downloads only when the account's picture has changed — the address is
     * compared without its signature, which changes on every request for the
     * same file. A failed download keeps whatever was saved before.
     */
    suspend fun sync(userId: Long, url: String) = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext
        val key = keyOf(url)
        if (file(userId) != null && File(folder, "$userId.key").takeIf { it.isFile }?.readText() == key) {
            return@withContext
        }

        val bytes = runCatching {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            try {
                if (connection.responseCode !in 200..299) return@runCatching null
                connection.inputStream.use { it.readBytes() }
            } finally {
                connection.disconnect()
            }
        }.getOrNull()

        if (bytes != null && bytes.isNotEmpty() && bytes.size <= MAX_BYTES) write(userId, bytes, key)
    }

    /** Remove every saved picture. */
    fun clear() {
        folder.deleteRecursively()
        _version.value = _version.value + 1
    }

    private fun write(userId: Long, bytes: ByteArray, key: String) {
        folder.mkdirs()
        // Written beside and moved into place, so a screen reading the file
        // never sees half of it.
        val target = File(folder, "$userId.img")
        val partial = File(folder, "$userId.part")
        partial.writeBytes(bytes)
        if (!partial.renameTo(target)) {
            target.delete()
            partial.renameTo(target)
        }
        File(folder, "$userId.key").writeText(key)
        _version.value = _version.value + 1
    }

    private fun keyOf(url: String): String = url.substringBefore('?')

    private companion object {
        const val FOLDER = "avatar"

        /** The upload endpoint's own limit is 3 MB; anything far past it is not a picture. */
        const val MAX_BYTES = 8 * 1024 * 1024
    }
}
