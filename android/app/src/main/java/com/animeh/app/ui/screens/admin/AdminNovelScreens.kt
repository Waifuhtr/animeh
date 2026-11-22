package com.animeh.app.ui.screens.admin

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.HorizontalRule
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.Publish
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.animeh.app.data.remote.dto.NovelImageDto
import com.animeh.app.novel.NovelBlock
import com.animeh.app.novel.NovelMarkup
import com.animeh.app.novel.NovelReaderSettings
import com.animeh.app.novel.NovelTheme
import com.animeh.app.novel.PdfImporter
import com.animeh.app.ui.components.EmptyState
import com.animeh.app.ui.theme.AccentBright
import com.animeh.app.ui.theme.AccentPrimary
import com.animeh.app.ui.theme.StatusError
import com.animeh.app.ui.theme.StatusSuccess
import com.animeh.app.ui.theme.StatusWarning
import com.animeh.app.ui.theme.SurfaceCard
import com.animeh.app.ui.theme.TextMuted
import com.animeh.app.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/* ── The chapter list ────────────────────────────────────────────────── */

/**
 * A novel's chapters, drafts among them.
 *
 * Drafts are what an import produces, so they are marked plainly and each
 * one has its switch; "Tümünü yayınla" is the last step once they have been
 * read through.
 */
@Composable
fun AdminNovelChaptersScreen(
    onBack: () -> Unit,
    onEdit: (chapterId: Long) -> Unit,
    onImport: () -> Unit,
    onPreview: (chapterId: Long) -> Unit,
    viewModel: AdminNovelChaptersViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var confirmDelete by remember { mutableStateOf<NovelChapterRow?>(null) }

    // Back from the editor or an import: the list may have changed.
    LaunchedEffect(Unit) { viewModel.load() }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.dismissMessage()
        }
    }

    AdminScaffold(
        title = state.title.ifBlank { "Roman bölümleri" },
        onBack = onBack,
        snackbarHost = snackbar,
        actions = {
            IconButton(onClick = onImport) { Icon(Icons.Filled.FileUpload, "İçe aktar (EPUB / PDF / TXT)") }
            IconButton(onClick = { onEdit(0L) }) { Icon(Icons.Filled.Add, "Yeni bölüm") }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.loading) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                return@Column
            }

            if (state.chapters.isEmpty()) {
                EmptyState("Bu romanda henüz bölüm yok.\nSağ üstten yeni bölüm yaz ya da EPUB, PDF, TXT içe aktar.", Icons.AutoMirrored.Filled.MenuBook)
                return@Column
            }

            if (state.drafts > 0) {
                Card(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    colors = CardDefaults.cardColors(containerColor = StatusWarning.copy(alpha = 0.12f)),
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${state.drafts} taslak bölüm", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Okuyucular taslakları görmez. Kontrol edip yayınla.",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary,
                            )
                        }
                        TextButton(onClick = viewModel::publishAllDrafts, enabled = !state.busy) {
                            Text("Tümünü yayınla")
                        }
                    }
                }
            }

            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(state.chapters, key = { it.id }) { chapter ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onEdit(chapter.id) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            chapter.number,
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Serif),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.width(48.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(chapter.label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                            Text(
                                buildString {
                                    append(if (chapter.words > 0) "${chapter.words} kelime · ${chapter.minutes} dk" else "Metin yok")
                                    append(if (chapter.published) " · Yayında" else " · Taslak")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (chapter.published) StatusSuccess else StatusWarning,
                            )
                        }
                        Switch(checked = chapter.published, onCheckedChange = { viewModel.setPublished(chapter.id, it) })
                        IconButton(onClick = { onPreview(chapter.id) }) { Icon(Icons.Filled.Visibility, "Önizle") }
                        IconButton(onClick = { confirmDelete = chapter }) { Icon(Icons.Filled.Delete, "Sil", tint = StatusError) }
                    }
                    HorizontalDivider(color = TextMuted.copy(alpha = 0.12f))
                }
            }
        }
    }

    confirmDelete?.let { chapter ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("\"${chapter.label}\" silinsin mi?") },
            text = { Text("Metin ve görsel kayıtları silinir. Kovadaki görsel dosyaları yerinde kalır.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete(chapter.id)
                    confirmDelete = null
                }) { Text("Sil", color = StatusError) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Vazgeç") } },
        )
    }
}

/* ── The editor ──────────────────────────────────────────────────────── */

/**
 * One chapter on the server: number, title, text, pictures, published.
 */
@Composable
fun AdminNovelEditorScreen(
    onBack: () -> Unit,
    viewModel: AdminNovelEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var body by remember { mutableStateOf(TextFieldValue("")) }
    var loadedBody by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri?.let(viewModel::addImage)
    }

    // The body is loaded once into the field; after that the field is the
    // source of truth and the view model only hears about changes.
    LaunchedEffect(state.loading) {
        if (!state.loading && !loadedBody) {
            body = TextFieldValue(state.body)
            loadedBody = true
        }
    }

    LaunchedEffect(state.pendingInsert) {
        state.pendingInsert?.let { ref ->
            body = insertBlock(body, ref)
            viewModel.setBody(body.text)
            viewModel.consumeInsert()
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.dismissMessage()
        }
    }

    BackHandler(enabled = state.dirty) { confirmLeave = true }

    AdminScaffold(
        title = if (state.chapterId > 0) "Bölümü düzenle" else "Yeni bölüm",
        onBack = { if (state.dirty) confirmLeave = true else onBack() },
        snackbarHost = snackbar,
        actions = {
            IconButton(onClick = { viewModel.save() }, enabled = !state.saving && !state.loading) {
                if (state.saving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Icon(Icons.Filled.Save, "Kaydet")
            }
        },
    ) { padding ->
        if (state.loading) {
            Box(Modifier.padding(padding).fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            return@AdminScaffold
        }

        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = state.number,
                    onValueChange = viewModel::setNumber,
                    label = { Text("No") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.width(84.dp),
                )
                Spacer(Modifier.width(10.dp))
                OutlinedTextField(
                    value = state.title,
                    onValueChange = viewModel::setTitle,
                    label = { Text("Bölüm başlığı") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (state.published) "Yayında" else "Taslak — okuyucular görmez",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (state.published) StatusSuccess else StatusWarning,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = state.published, onCheckedChange = viewModel::setPublished)
            }

            NovelTextEditor(
                value = body,
                onValueChange = {
                    body = it
                    viewModel.setBody(it.text)
                },
                images = state.images,
                onAddImage = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                addingImage = state.uploadingImage,
                modifier = Modifier.weight(1f),
            )
        }
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Kaydedilmemiş değişiklikler var") },
            text = { Text("Çıkarsan yaptığın değişiklikler kaybolur.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLeave = false
                    viewModel.save { onBack() }
                }) { Text("Kaydet ve çık") }
            },
            dismissButton = {
                TextButton(onClick = {
                    confirmLeave = false
                    onBack()
                }) { Text("Kaydetmeden çık", color = StatusError) }
            },
        )
    }
}

/**
 * The text field, its formatting bar, and a preview of exactly what the
 * reader will draw.
 *
 * The marks are typed into the text rather than hidden behind styling: the
 * same text is what the server stores and what an import produced, and
 * seeing a stray `**` is how one gets fixed.
 */
@Composable
fun NovelTextEditor(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    images: Map<String, NovelImageDto> = emptyMap(),
    localImages: Map<String, ByteArray> = emptyMap(),
    onAddImage: (() -> Unit)? = null,
    addingImage: Boolean = false,
) {
    var preview by remember { mutableStateOf(false) }

    Column(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolButton(Icons.Filled.FormatBold, "Kalın", !preview) { onValueChange(wrap(value, "**")) }
            ToolButton(Icons.Filled.FormatItalic, "Eğik", !preview) { onValueChange(wrap(value, "*")) }
            ToolButton(Icons.Filled.Title, "Başlık", !preview) { onValueChange(prefixLine(value, "# ")) }
            ToolButton(Icons.Filled.FormatQuote, "Alıntı", !preview) { onValueChange(prefixLine(value, "> ")) }
            ToolButton(Icons.Filled.HorizontalRule, "Sahne arası", !preview) { onValueChange(insertBlock(value, "***")) }
            if (onAddImage != null) {
                if (addingImage) {
                    Box(Modifier.size(48.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) }
                } else {
                    ToolButton(Icons.Filled.AddPhotoAlternate, "Görsel ekle", !preview) { onAddImage() }
                }
            }
            Spacer(Modifier.width(8.dp))
            FilterChip(
                selected = preview,
                onClick = { preview = !preview },
                label = { Text(if (preview) "Düzenle" else "Önizle") },
                leadingIcon = { Icon(if (preview) Icons.Filled.Edit else Icons.Filled.Visibility, null, Modifier.size(18.dp)) },
            )
        }

        if (preview) {
            val settings = remember { NovelReaderSettings(fontSize = 17, theme = NovelTheme.DARK) }
            val blocks = remember(value.text) { NovelMarkup.parse(value.text) }

            LazyColumn(
                Modifier.fillMaxWidth().weight(1f).background(settings.theme.background),
                contentPadding = PaddingValues(20.dp),
            ) {
                items(blocks.size) { index ->
                    NovelBlock(blocks[index], settings, images = images, localImages = localImages)
                }
            }
        } else {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = {
                    Text(
                        "Bölüm metnini buraya yaz ya da yapıştır.\n\nParagraflar arasında boş satır bırak.\n# Başlık   **kalın**   *eğik*   > alıntı   *** sahne arası",
                        color = TextMuted,
                    )
                },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Serif),
                modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp),
            )
        }

        Text(
            "${wordsIn(value.text)} kelime",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun ToolButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) { Icon(icon, label) }
}

/** Put [mark] on both sides of the selection, or at the cursor. */
private fun wrap(value: TextFieldValue, mark: String): TextFieldValue {
    val start = value.selection.min
    val end = value.selection.max
    val text = value.text.substring(0, start) + mark + value.text.substring(start, end) + mark + value.text.substring(end)

    return value.copy(
        text = text,
        selection = if (start == end) TextRange(start + mark.length) else TextRange(start + mark.length, end + mark.length),
    )
}

/** Put [prefix] at the start of the line the cursor is on. */
private fun prefixLine(value: TextFieldValue, prefix: String): TextFieldValue {
    val cursor = value.selection.min
    val lineStart = value.text.lastIndexOf('\n', (cursor - 1).coerceAtLeast(0)).let { if (it < 0 || cursor == 0) 0 else it + 1 }
    val text = value.text.substring(0, lineStart) + prefix + value.text.substring(lineStart)

    return value.copy(text = text, selection = TextRange(cursor + prefix.length))
}

/** Put [block] on lines of its own at the cursor, blank lines around it. */
fun insertBlock(value: TextFieldValue, block: String): TextFieldValue {
    val cursor = value.selection.max.coerceIn(0, value.text.length)
    val before = value.text.substring(0, cursor).trimEnd('\n', ' ')
    val after = value.text.substring(cursor).trimStart('\n', ' ')
    val head = if (before.isEmpty()) "" else "$before\n\n"
    val inserted = "$head$block\n\n"

    return TextFieldValue(text = inserted + after, selection = TextRange(inserted.length))
}

/* ── Importing ───────────────────────────────────────────────────────── */

/**
 * EPUB, PDF, TXT or pasted text → chapters, checked and corrected here, then
 * sent as drafts.
 */
@Composable
fun AdminNovelImportScreen(
    onBack: () -> Unit,
    viewModel: AdminNovelImportViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var editing by remember { mutableStateOf<ImportItem?>(null) }
    var pasting by remember { mutableStateOf(false) }

    val pickEpub = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { viewModel.pick(ImportSource.EPUB, it) }
    }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { viewModel.pick(ImportSource.PDF, it) }
    }
    val pickText = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { viewModel.pick(ImportSource.TEXT, it) }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.dismissMessage()
        }
    }

    AdminScaffold(title = "Roman içe aktar", onBack = onBack, snackbarHost = snackbar) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = SurfaceCard)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Kaynak seç", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Dosya telefonda bölümlere ayrılır. Göndermeden önce her bölümü açıp düzeltebilirsin; bölümler taslak olarak yüklenir.",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            OutlinedButton(onClick = { pickEpub.launch(arrayOf("application/epub+zip", "application/octet-stream", "application/zip")) }) { Text("EPUB") }
                            OutlinedButton(onClick = { pickPdf.launch(arrayOf("application/pdf")) }) { Text("PDF") }
                            OutlinedButton(onClick = { pickText.launch(arrayOf("text/plain", "text/*")) }) { Text("TXT") }
                            OutlinedButton(onClick = { pasting = true }) { Text("Metin yapıştır") }
                        }
                        if (state.fileName.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text("${state.source?.label}: ${state.fileName}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            if (state.source == ImportSource.PDF) {
                item { PdfOptions(state, viewModel) }
            }

            if (state.source == ImportSource.TEXT || state.source == ImportSource.PASTE) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "\"Bölüm 1\", \"Chapter 1\", \"# Başlık\" satırlarından bölümlere ayır",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = state.splitByHeadings, onCheckedChange = viewModel::setSplitByHeadings)
                    }
                }
            }

            if (state.parsing) {
                item {
                    Column {
                        Text("Dosya okunuyor…", style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.height(6.dp))
                        if (state.parseProgress > 0f) {
                            LinearProgressIndicator(progress = { state.parseProgress }, modifier = Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            if (state.items.isNotEmpty()) {
                item { ImportSummary(state, viewModel) }

                items(state.items, key = { it.key }) { item ->
                    ImportRow(
                        item = item,
                        isFirst = state.items.firstOrNull()?.key == item.key,
                        onToggle = { viewModel.toggle(item.key) },
                        onEdit = { editing = item },
                        onMerge = { viewModel.mergeWithPrevious(item.key) },
                    )
                }

                item {
                    Spacer(Modifier.height(8.dp))
                    if (state.uploading) {
                        Text("Yükleniyor: ${state.uploaded} / ${state.uploadTotal}", style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { state.uploaded.toFloat() / state.uploadTotal.coerceAtLeast(1) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else if (state.finished) {
                        Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Bölüm listesine dön") }
                    } else {
                        Button(
                            onClick = viewModel::upload,
                            enabled = state.selectedCount > 0,
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        ) {
                            Icon(Icons.Filled.Publish, null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (state.publish) "${state.selectedCount} bölümü yükle ve yayınla"
                                else "${state.selectedCount} bölümü taslak olarak yükle"
                            )
                        }
                    }
                }
            }
        }
    }

    editing?.let { item ->
        ImportChapterEditor(
            item = item,
            onDismiss = { editing = null },
            onSave = { title, body, images ->
                viewModel.edit(item.key, title, body, images)
                editing = null
            },
        )
    }

    if (pasting) {
        PasteDialog(
            onDismiss = { pasting = false },
            onDone = { text ->
                pasting = false
                viewModel.paste(text)
            },
        )
    }
}

@Composable
private fun PdfOptions(state: NovelImportState, viewModel: AdminNovelImportViewModel) {
    Card(colors = CardDefaults.cardColors(containerColor = SurfaceCard)) {
        Column(Modifier.padding(16.dp)) {
            Text("PDF nasıl okunsun?", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.pdfMode == PdfImporter.Mode.TEXT,
                    onClick = { viewModel.setPdfMode(PdfImporter.Mode.TEXT) },
                    label = { Text("Metin + görseller") },
                )
                FilterChip(
                    selected = state.pdfMode == PdfImporter.Mode.PAGES,
                    onClick = { viewModel.setPdfMode(PdfImporter.Mode.PAGES) },
                    label = { Text("Sayfa görseli") },
                )
            }
            Text(
                if (state.pdfMode == PdfImporter.Mode.TEXT) {
                    "Yazılar düzenlenebilir metin olur, sayfadaki resimler ayrıca eklenir."
                } else {
                    "Her sayfa olduğu gibi resim olarak eklenir. Taranmış PDF'ler ve resimli sayfalar için."
                },
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
            )
            Spacer(Modifier.height(10.dp))
            var pages by remember(state.pagesPerChapter) { mutableStateOf(state.pagesPerChapter.toString()) }
            OutlinedTextField(
                value = pages,
                onValueChange = { pages = it.filter(Char::isDigit).take(3) },
                label = { Text("Yer imi yoksa: kaç sayfada bir bölüm (0 = tek bölüm)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                trailingIcon = {
                    TextButton(onClick = { viewModel.setPagesPerChapter(pages.toIntOrNull() ?: 0) }) { Text("Uygula") }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ImportSummary(state: NovelImportState, viewModel: AdminNovelImportViewModel) {
    Card(colors = CardDefaults.cardColors(containerColor = SurfaceCard)) {
        Column(Modifier.padding(16.dp)) {
            if (state.bookTitle.isNotBlank()) {
                Text(state.bookTitle, style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Serif), fontWeight = FontWeight.SemiBold)
                if (state.bookAuthor.isNotBlank()) Text(state.bookAuthor, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(8.dp))
            }
            Text(
                "${state.items.size} bölüm bulundu, ${state.selectedCount} tanesi seçili.",
                style = MaterialTheme.typography.labelLarge,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = state.startNumber,
                onValueChange = viewModel::setStartNumber,
                label = { Text("İlk bölümün numarası") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Hemen yayınla", style = MaterialTheme.typography.labelLarge)
                    Text(
                        if (state.publish) "Okuyucular yüklenir yüklenmez görür." else "Taslak: önce kontrol edip sonra yayınlarsın.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                    )
                }
                Switch(checked = state.publish, onCheckedChange = viewModel::setPublish)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { viewModel.selectAll(true) }) { Text("Hepsini seç") }
                TextButton(onClick = { viewModel.selectAll(false) }) { Text("Hiçbiri") }
                TextButton(onClick = viewModel::dropFrontMatter) { Text("Kapak/telif sayfalarını çıkar") }
            }
        }
    }
}

@Composable
private fun ImportRow(
    item: ImportItem,
    isFirst: Boolean,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onMerge: () -> Unit,
) {
    Surface(
        color = if (item.selected) SurfaceCard else SurfaceCard.copy(alpha = 0.4f),
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = item.selected, onCheckedChange = { onToggle() })
            Column(Modifier.weight(1f).clickable(onClick = onEdit)) {
                Text(
                    item.chapter.title,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (item.selected) MaterialTheme.colorScheme.onSurface else TextMuted,
                )
                Text(
                    buildString {
                        append("${item.words} kelime")
                        if (item.chapter.images.isNotEmpty()) append(" · ${item.chapter.images.size} görsel")
                        if (item.chapter.looksLikeFrontMatter) append(" · kapak/telif sayfası olabilir")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                )
            }
            if (!isFirst) {
                IconButton(onClick = onMerge) { Icon(Icons.AutoMirrored.Filled.MergeType, "Öncekiyle birleştir") }
            }
            IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, "Düzenle") }
        }
    }
}

/**
 * Edit one chapter of an import, before anything is sent: its title, its
 * text, and its pictures — remove one by deleting its line, add one from the
 * gallery.
 */
@Composable
private fun ImportChapterEditor(
    item: ImportItem,
    onDismiss: () -> Unit,
    onSave: (title: String, body: String, images: Map<String, ByteArray>) -> Unit,
) {
    val context = LocalContext.current
    var title by remember(item.key) { mutableStateOf(item.chapter.title) }
    var body by remember(item.key) { mutableStateOf(TextFieldValue(item.chapter.body)) }
    val images = remember(item.key) { mutableStateMapOf<String, ByteArray>().apply { putAll(item.chapter.images) } }
    var pending by remember { mutableStateOf<Uri?>(null) }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? -> pending = uri }

    LaunchedEffect(pending) {
        val uri = pending ?: return@LaunchedEffect
        val bytes = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        }
        if (bytes != null) {
            val name = "e%03d.jpg".format(images.size + 1)
            images[name] = bytes
            body = insertBlock(body, "![](file:$name)")
        }
        pending = null
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text("Vazgeç") }
                    Text("Bölümü düzenle", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        // Only the pictures the text still names travel on.
                        val used = Regex("""\(file:([^)\s]+)\)""").findAll(body.text).map { it.groupValues[1] }.toSet()
                        onSave(title.trim().ifBlank { item.chapter.title }, body.text, images.filterKeys { it in used })
                    }) { Text("Tamam") }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Bölüm başlığı") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
                Spacer(Modifier.height(4.dp))
                NovelTextEditor(
                    value = body,
                    onValueChange = { body = it },
                    localImages = images,
                    onAddImage = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun PasteDialog(onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().imePadding().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text("Vazgeç") }
                    Text("Metin yapıştır", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onDone(text) }, enabled = text.isNotBlank()) { Text("Devam") }
                }
                Text(
                    "Bir ya da birden fazla bölümü yapıştır. \"Bölüm 3\" gibi satırlar varsa oradan ayrılır.",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Serif),
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
            }
        }
    }
}
