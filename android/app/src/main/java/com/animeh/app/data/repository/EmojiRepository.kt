package com.animeh.app.data.repository

import com.animeh.app.core.AppResult
import com.animeh.app.data.local.SnapshotCache
import com.animeh.app.data.remote.ApiErrorMapper
import com.animeh.app.data.remote.PublicApi
import com.animeh.app.data.remote.dto.EmojiDto
import com.animeh.app.data.remote.dto.EmojiListDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The custom emojis, for everywhere text is drawn or typed.
 *
 * One list for the whole app, held here: a chat line, a review and the
 * reaction bar all look names up in the same map. The last copy is kept on
 * the phone, so emojis in a review draw the moment it opens and offline too;
 * a fresh copy is asked for on every launch and after an administrator
 * changes the list.
 */
@Singleton
class EmojiRepository @Inject constructor(
    private val publicApi: PublicApi,
    private val snapshotCache: SnapshotCache,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _list = MutableStateFlow<List<EmojiDto>>(emptyList())
    val list: StateFlow<List<EmojiDto>> = _list.asStateFlow()

    private val _byName = MutableStateFlow<Map<String, EmojiDto>>(emptyMap())

    /** Shortcode (without colons) → emoji. */
    val byName: StateFlow<Map<String, EmojiDto>> = _byName.asStateFlow()

    private var loadedCache = false

    /** The kept copy first, then the server's. Safe to call often. */
    fun refresh() {
        scope.launch {
            if (!loadedCache) {
                loadedCache = true
                snapshotCache.read<EmojiListDto>(KEY)?.let { publish(it.emojis) }
            }

            val result = ApiErrorMapper.call { publicApi.emojis() }
            if (result is AppResult.Success) {
                publish(result.data.emojis)
                snapshotCache.write(KEY, result.data)
            }
        }
    }

    /** After an administrator added, renamed or removed one. */
    fun replace(emojis: List<EmojiDto>) {
        publish(emojis)
        scope.launch { snapshotCache.write(KEY, EmojiListDto(emojis = emojis)) }
    }

    private fun publish(emojis: List<EmojiDto>) {
        _list.value = emojis
        _byName.value = emojis.associateBy { it.name }
    }

    private companion object {
        const val KEY = "emojis"
    }
}
