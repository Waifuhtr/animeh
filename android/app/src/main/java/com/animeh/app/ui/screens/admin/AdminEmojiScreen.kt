package com.animeh.app.ui.screens.admin

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.animeh.app.core.AppResult
import com.animeh.app.core.UiState
import com.animeh.app.core.explain
import com.animeh.app.data.remote.dto.EmojiDto
import com.animeh.app.data.repository.AdminRepository
import com.animeh.app.data.repository.EmojiRepository
import com.animeh.app.ui.components.EmptyState
import com.animeh.app.ui.components.ErrorState
import com.animeh.app.ui.emoji.EmojiImage
import com.animeh.app.ui.theme.SurfaceCard
import com.animeh.app.ui.theme.TextMuted
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The site's own emojis.
 *
 * Added like frames: pick one picture or a whole folder of them, and each
 * becomes `:its_name:` everywhere — in a watch party's chat and reactions and
 * in reviews. Moving pictures (GIF, animated WebP, APNG) play wherever they
 * are drawn.
 */
@Composable
fun AdminEmojiScreen(
    onBack: () -> Unit,
    viewModel: AdminEmojiViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    var pending by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var editing by remember { mutableStateOf<EmojiDto?>(null) }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        pending = uris
    }

    if (pending.isNotEmpty()) {
        var name by remember(pending) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pending = emptyList() },
            title = { Text(if (pending.size == 1) "Emoji ekle" else "${pending.size} emoji ekle") },
            text = {
                Column {
                    if (pending.size == 1) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it.take(32) },
                            label = { Text("Kısa ad (boşsa dosya adı)") },
                            placeholder = { Text("gulen_kedi") },
                            singleLine = true,
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(
                        "Sohbette :ad: diye yazılır. Küçük harf, rakam ve alt çizgi. " +
                            "PNG, GIF veya WebP; hareketli olabilir. En fazla 512 KB ve 512×512.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val chosen = pending
                    pending = emptyList()
                    viewModel.upload(chosen, name)
                }) { Text("Yükle") }
            },
            dismissButton = { TextButton(onClick = { pending = emptyList() }) { Text("Vazgeç") } },
        )
    }

    editing?.let { emoji ->
        var name by remember(emoji.id) { mutableStateOf(emoji.name) }
        AlertDialog(
            onDismissRequest = { editing = null },
            icon = { EmojiImage(emoji, 48.dp) },
            title = { Text(":${emoji.name}:") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(32) },
                    label = { Text("Kısa ad") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    editing = null
                    viewModel.rename(emoji.id, name)
                }) { Text("Kaydet") }
            },
            dismissButton = {
                TextButton(onClick = {
                    editing = null
                    viewModel.delete(emoji.id)
                }) { Text("Sil", color = MaterialTheme.colorScheme.error) }
            },
        )
    }

    AdminScaffold(
        "Emojiler",
        onBack,
        snackbarHost = snackbar,
        actions = {
            IconButton(onClick = { pick.launch("image/*") }, enabled = !busy) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.Add, "Emoji ekle")
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (val current = state) {
                is UiState.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }

                is UiState.Error -> ErrorState(current.error, onRetry = viewModel::load)

                is UiState.Empty -> EmptyState(
                    "Henüz emoji yok. Sağ üstteki + ile bir ya da birden çok resim seç.",
                    Icons.Filled.EmojiEmotions,
                )

                is UiState.Success -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(88.dp),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(current.data, key = { it.id }) { emoji ->
                        Column(
                            Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { editing = emoji }
                                .padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Surface(color = SurfaceCard, shape = RoundedCornerShape(12.dp)) {
                                EmojiImage(emoji, 48.dp, Modifier.padding(8.dp))
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                ":${emoji.name}:",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (emoji.animated) {
                                Text("hareketli", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            }
                        }
                    }
                }
            }
        }
    }
}

@HiltViewModel
class AdminEmojiViewModel @Inject constructor(
    private val repository: AdminRepository,
    private val emojis: EmojiRepository,
) : ViewModel() {

    private val _state = MutableStateFlow<UiState<List<EmojiDto>>>(UiState.Loading)
    val state: StateFlow<UiState<List<EmojiDto>>> = _state.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            when (val result = repository.emojis()) {
                is AppResult.Success -> {
                    _state.value = if (result.data.isEmpty()) UiState.Empty else UiState.Success(result.data)
                    // The rest of the app sees the change at once.
                    emojis.replace(result.data)
                }
                is AppResult.Failure -> _state.value = UiState.Error(result.error)
            }
        }
    }

    fun upload(uris: List<Uri>, name: String) {
        viewModelScope.launch {
            _busy.value = true
            when (val result = repository.uploadEmojis(uris, name)) {
                is AppResult.Success -> {
                    val added = result.data.emojis.size
                    val failed = result.data.failed
                    _message.value = buildString {
                        append(if (added == 1) ":${result.data.emojis.first().name}: eklendi" else "$added emoji eklendi")
                        if (failed.isNotEmpty()) {
                            append(" · eklenemeyen: ")
                            append(failed.joinToString { "${it.filename} (${it.message})" })
                        }
                    }
                    load()
                }
                is AppResult.Failure -> _message.value = result.error.explain()
            }
            _busy.value = false
        }
    }

    fun rename(id: Long, name: String) {
        viewModelScope.launch {
            when (val result = repository.renameEmoji(id, name)) {
                is AppResult.Success -> load()
                is AppResult.Failure -> _message.value = result.error.explain()
            }
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch {
            when (val result = repository.deleteEmoji(id)) {
                is AppResult.Success -> load()
                is AppResult.Failure -> _message.value = result.error.explain()
            }
        }
    }

    fun messageShown() {
        _message.value = null
    }
}
