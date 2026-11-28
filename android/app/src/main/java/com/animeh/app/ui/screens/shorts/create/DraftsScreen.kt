package com.animeh.app.ui.screens.shorts.create

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.animeh.app.R
import com.animeh.app.data.local.dao.TokDraftDao
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

private val DraftsBg = Color(0xFF000000)
private val DraftsCard = Color(0xFF121212)
private val DraftsRed = Color(0xFFFE2C55)
private val DraftsCyan = Color(0xFF25F4EE)
private val DraftsMuted = Color(0xFF8A8B8F)

@Immutable
data class DraftItemUi(
    val draft: TokDraft,
    val sourceExists: Boolean,
    val thumbnail: Bitmap?,
    val formattedDate: String,
)

@Immutable
data class TokDraftsUiState(
    val loading: Boolean = true,
    val items: List<DraftItemUi> = emptyList(),
)

@HiltViewModel
class TokDraftsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val draftDao: TokDraftDao,
) : ViewModel() {

    private val _state = MutableStateFlow(TokDraftsUiState())
    val state: StateFlow<TokDraftsUiState> = _state.asStateFlow()

    private val thumbCache = mutableMapOf<String, Bitmap?>()
    private val dateFormatter = SimpleDateFormat("d MMM yyyy, HH:mm", Locale("tr", "TR"))

    init {
        viewModelScope.launch {
            draftDao.all().collectLatest { entities ->
                val resolved = withContext(Dispatchers.IO) {
                    entities.map { entity ->
                        val draft = DraftMapper.fromEntity(entity)
                        val exists = checkSourceExists(draft.sourceUri)
                        val thumb = if (exists) loadThumbnail(draft) else null
                        val ts = if (draft.updatedAt > 0L) draft.updatedAt else draft.createdAt
                        val dateStr = if (ts > 0L) dateFormatter.format(Date(ts)) else ""
                        DraftItemUi(
                            draft = draft,
                            sourceExists = exists,
                            thumbnail = thumb,
                            formattedDate = dateStr,
                        )
                    }
                }
                _state.update { it.copy(loading = false, items = resolved) }
            }
        }
    }

    fun delete(draftId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            draftDao.delete(draftId)
        }
    }

    private fun checkSourceExists(uriString: String): Boolean {
        if (uriString.isBlank()) return false
        val uri = Uri.parse(uriString)
        return when (uri.scheme) {
            "file" -> {
                val path = uri.path ?: return false
                val file = File(path)
                file.isFile && file.length() > 0L
            }
            "content" -> runCatching {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { true } == true
            }.getOrDefault(false)
            else -> false
        }
    }

    private fun loadThumbnail(draft: TokDraft): Bitmap? {
        val key = "${draft.id}|${draft.sourceUri}|${draft.edits.coverMs}"
        if (thumbCache.containsKey(key)) return thumbCache[key]

        val retriever = MediaMetadataRetriever()
        val bitmap = try {
            val uri = Uri.parse(draft.sourceUri)
            val bound = if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                retriever.setDataSource(uri.path)
                true
            } else {
                val fd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
                if (fd != null) {
                    fd.use { retriever.setDataSource(it.fileDescriptor) }
                    true
                } else {
                    false
                }
            }
            if (!bound) {
                null
            } else {
                val atUs = if (draft.edits.coverMs >= 0L) draft.edits.coverMs * 1_000L else 500_000L
                val raw = retriever.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                raw?.let { scaleDown(it, THUMB_MAX_EDGE) }
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
        thumbCache[key] = bitmap
        return bitmap
    }

    private fun scaleDown(source: Bitmap, maxEdge: Int): Bitmap {
        val longest = maxOf(source.width, source.height)
        if (longest <= maxEdge || longest <= 0) return source
        val factor = maxEdge.toFloat() / longest
        val scaled = Bitmap.createScaledBitmap(
            source,
            (source.width * factor).toInt().coerceAtLeast(1),
            (source.height * factor).toInt().coerceAtLeast(1),
            true,
        )
        if (scaled !== source) source.recycle()
        return scaled
    }

    override fun onCleared() {
        thumbCache.values.forEach { bmp ->
            if (bmp != null && !bmp.isRecycled) runCatching { bmp.recycle() }
        }
        thumbCache.clear()
        super.onCleared()
    }

    private companion object {
        const val THUMB_MAX_EDGE = 240
    }
}

@Composable
fun TokDraftsScreen(
    onBack: () -> Unit,
    onOpenDraft: (TokDraft) -> Unit,
) {
    val viewModel: TokDraftsViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val missingSourceMsg = stringResource(R.string.tok_drafts_missing_source)
    var pendingDeleteId by remember { mutableStateOf<Long?>(null) }

    Scaffold(
        containerColor = DraftsBg,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = DraftsBg,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                ),
                title = {
                    Text(
                        text = stringResource(R.string.tok_drafts_title),
                        fontWeight = FontWeight.Bold,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.tok_studio_close),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(DraftsBg),
        ) {
            when {
                state.loading -> {
                    CircularProgressIndicator(
                        color = DraftsRed,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                state.items.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.VideoFile,
                            contentDescription = null,
                            tint = DraftsMuted,
                            modifier = Modifier.size(48.dp),
                        )
                        Text(
                            text = stringResource(R.string.tok_drafts_empty),
                            color = DraftsMuted,
                            fontSize = 14.sp,
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(state.items, key = { it.draft.id }) { item ->
                            DraftRowCard(
                                item = item,
                                onOpen = {
                                    if (item.sourceExists) {
                                        onOpenDraft(item.draft)
                                    } else {
                                        scope.launch { snackbar.showSnackbar(missingSourceMsg) }
                                    }
                                },
                                onDelete = { pendingDeleteId = item.draft.id },
                            )
                        }
                    }
                }
            }
        }
    }

    val deleteId = pendingDeleteId
    if (deleteId != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            containerColor = DraftsCard,
            title = { Text(stringResource(R.string.tok_drafts_delete_title), color = Color.White) },
            text = { Text(stringResource(R.string.tok_drafts_delete_body), color = DraftsMuted) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.delete(deleteId)
                        pendingDeleteId = null
                    },
                ) {
                    Text(stringResource(R.string.tok_studio_delete), color = DraftsRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) {
                    Text(stringResource(R.string.tok_studio_cancel), color = DraftsMuted)
                }
            },
        )
    }
}

@Composable
private fun DraftRowCard(
    item: DraftItemUi,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(DraftsCard)
            .clickable(onClick = onOpen)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(64.dp)
                .aspectRatio(3f / 4f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = item.thumbnail
            if (item.sourceExists && bmp != null && !bmp.isRecycled) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = if (item.sourceExists) Icons.Default.VideoFile else Icons.Default.BrokenImage,
                    contentDescription = null,
                    tint = if (item.sourceExists) DraftsMuted else DraftsRed,
                    modifier = Modifier.size(26.dp),
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val title = item.draft.description.ifBlank {
                item.draft.edits.coverText.ifBlank {
                    stringResource(R.string.tok_drafts_untitled)
                }
            }
            Text(
                text = title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (item.formattedDate.isNotBlank()) {
                Text(
                    text = item.formattedDate,
                    color = DraftsMuted,
                    fontSize = 12.sp,
                )
            }

            if (!item.sourceExists) {
                Text(
                    text = stringResource(R.string.tok_drafts_missing_source),
                    color = DraftsRed,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            } else if (item.draft.edits.needsEncode) {
                Text(
                    text = stringResource(R.string.tok_drafts_edited_badge),
                    color = DraftsCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Default.DeleteOutline,
                contentDescription = stringResource(R.string.tok_studio_delete),
                tint = DraftsMuted,
            )
        }
    }
}
