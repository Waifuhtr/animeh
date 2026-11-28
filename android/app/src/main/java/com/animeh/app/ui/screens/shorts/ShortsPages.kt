package com.animeh.app.ui.screens.shorts

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.animeh.app.R
import com.animeh.app.data.remote.dto.ShortDto
import com.animeh.app.data.remote.dto.ShortNotificationDto
import com.animeh.app.data.remote.dto.ShortStatsDto
import com.animeh.app.data.repository.ShortsRepository
import com.animeh.app.ui.components.EmptyState
import com.animeh.app.ui.theme.AccentPrimary
import com.animeh.app.ui.theme.SurfaceOverlay
import com.animeh.app.ui.theme.TextSecondary

/**
 * The pages around the feed: a hashtag, a sound, a creator, search and upload.
 *
 * The first three are one grid under a different heading, so they share
 * [ShortGridPage] and differ only in the header they put above it.
 */

@Composable
fun ShortTagScreen(
    onBack: () -> Unit,
    onOpenShort: (Long) -> Unit,
    viewModel: ShortTagViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    ShortGridPage(
        state = state,
        onBack = onBack,
        onMessageShown = viewModel::messageShown,
        onOpenShort = onOpenShort,
        onRetry = viewModel::load,
        onLoadMore = viewModel::loadMore,
    ) {
        PageHeader(
            title = state.title,
            subtitle = stringResource(R.string.tok_tag_videos, state.subtitle.toIntOrNull() ?: 0),
            icon = TokIcons.Hashtag,
        )
    }
}

@Composable
fun ShortSoundScreen(
    onBack: () -> Unit,
    onOpenShort: (Long) -> Unit,
    /** "Bu sesi kullan": open the camera with this sound. */
    onUseSound: (Long) -> Unit = {},
    viewModel: ShortSoundViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    val saved = stringResource(R.string.tok_sound_renamed)

    ShortGridPage(
        state = state,
        onBack = onBack,
        onMessageShown = viewModel::messageShown,
        onOpenShort = onOpenShort,
        onRetry = viewModel::load,
        onLoadMore = viewModel::loadMore,
    ) {
        PageHeader(
            title = state.title,
            subtitle = state.subtitle,
            cover = state.cover,
            icon = TokIcons.Music,
            // Only on a sound this account made: it is named on every video
            // that uses it, so it is the maker's name to give.
            onEdit = if (state.canRename) ({ editing = true }) else null,
        )
        if (state.soundId > 0L) {
            Button(
                onClick = { onUseSound(state.soundId) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = com.animeh.app.ui.screens.shorts.theme.TokColors.Red,
                    contentColor = androidx.compose.ui.graphics.Color.White,
                ),
                shape = RoundedCornerShape(4.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Icon(TokIcons.Music, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.tok_use_sound))
            }
        }
    }

    if (editing) {
        RenameSoundDialog(
            current = state.title,
            busy = state.renaming,
            onDismiss = { editing = false },
            onSave = { title ->
                viewModel.rename(title, saved)
                editing = false
            },
        )
    }
}

/** Naming a sound. */
@Composable
private fun RenameSoundDialog(
    current: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var text by remember(current) { mutableStateOf(current) }
    val clean = text.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tok_sound_rename)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(SOUND_TITLE_MAX) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.tok_sound_name)) },
                    supportingText = { Text("${text.length}/$SOUND_TITLE_MAX") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    stringResource(R.string.tok_sound_rename_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(clean) },
                enabled = !busy && clean.isNotEmpty() && clean != current,
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** Matches the server's limit. */
private const val SOUND_TITLE_MAX = 80

@Composable
fun ShortCreatorScreen(
    onBack: () -> Unit,
    onOpenShort: (Long) -> Unit,
    onEditProfile: () -> Unit,
    creatorId: Long? = null,
    viewModel: ShortCreatorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(creatorId) { creatorId?.let(viewModel::bind) }

    ShortGridPage(
        state = state,
        onBack = onBack,
        onMessageShown = viewModel::messageShown,
        onOpenShort = onOpenShort,
        onRetry = viewModel::load,
        onLoadMore = viewModel::loadMore,
    ) {
        CreatorHeader(state = state, onFollow = viewModel::toggleFollow, onEdit = onEditProfile)
    }
}

/**
 * One grid of covers under a heading.
 *
 * The three pages above are the same screen with a different heading, so the
 * heading arrives as a composable and everything else is written once.
 */
@Composable
private fun ShortGridPage(
    state: ShortGridState,
    onBack: () -> Unit,
    onMessageShown: () -> Unit,
    onOpenShort: (Long) -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    header: @Composable () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    val grid = rememberLazyGridState()

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            onMessageShown()
        }
    }

    // The next page, asked for two rows before the end rather than at it, so
    // the grid is already longer by the time a thumb gets there.
    LaunchedEffect(grid, state.items.size) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last ->
                if (state.items.isNotEmpty() && last >= state.items.size - PAGE_AHEAD) {
                    onLoadMore()
                }
            }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(state.title, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(TokIcons.Back, stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            if (state.loading) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                return@Box
            }

            LazyVerticalGrid(
                state = grid,
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                // A grid item lays its children over each other (it is a Box);
                // a page whose header is more than one row — the sound page's
                // title and its "Bu sesi kullan" button — needs them stacked.
                fullWidth { Column(Modifier.fillMaxWidth()) { header() } }

                if (state.items.isEmpty()) {
                    fullWidth {
                        // Three different reasons for an empty grid, and only
                        // one of them is "nobody has posted here". Saying that
                        // under a heading counting two videos is the page
                        // contradicting itself, and it leaves nothing to do
                        // about it either.
                        when {
                            state.failed -> EmptyState(
                                message = stringResource(R.string.tok_grid_failed),
                                actionLabel = stringResource(R.string.retry),
                                onAction = onRetry,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            state.countedButEmpty -> EmptyState(
                                message = stringResource(R.string.tok_grid_missing, state.total),
                                actionLabel = stringResource(R.string.retry),
                                onAction = onRetry,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            else -> EmptyState(
                                message = stringResource(R.string.tok_empty),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                items(state.items, key = { it.id }) { short ->
                    ShortTile(short = short, onClick = { onOpenShort(short.id) })
                }

                if (state.appending) {
                    fullWidth {
                        Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }
            }
        }
    }
}

/**
 * How many videos before the end the next page is asked for.
 *
 * Two rows. Enough that the grid has grown before a thumb reaches the bottom,
 * few enough that opening a page does not immediately fetch a second one.
 */
private const val PAGE_AHEAD = 6

/** A row that spans every column, for a heading or an empty state. */
private fun LazyGridScope.fullWidth(content: @Composable () -> Unit) {
    item(span = { GridItemSpan(maxLineSpan) }, contentType = "full") { content() }
}

@Composable
private fun PageHeader(
    title: String,
    subtitle: String,
    cover: String = "",
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onEdit: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (cover.isNotBlank()) {
            AsyncImage(
                model = cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(SurfaceOverlay),
            )
        } else {
            Box(
                Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(SurfaceOverlay),
                Alignment.Center,
            ) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(30.dp))
            }
        }

        Spacer(Modifier.width(14.dp))

        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }

        if (onEdit != null) {
            IconButton(onClick = onEdit) {
                Icon(TokIcons.Edit, stringResource(R.string.tok_sound_rename), tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun CreatorHeader(state: ShortGridState, onFollow: () -> Unit, onEdit: () -> Unit) {
    val uriHandler = LocalUriHandler.current

    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AsyncImage(
            model = state.cover,
            contentDescription = state.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(88.dp).clip(CircleShape).background(SurfaceOverlay),
        )

        Spacer(Modifier.height(10.dp))

        Text(state.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(state.subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)

        state.creator?.bio?.takeIf { it.isNotBlank() }?.let { bio ->
            Spacer(Modifier.height(10.dp))
            Text(
                bio,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }

        state.creator?.link?.takeIf { it.isNotBlank() }?.let { link ->
            Spacer(Modifier.height(6.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(TokIcons.Link, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    // Without the scheme, which nobody reads and which is the
                    // half most likely to push a real address off the line.
                    link.substringAfter("://"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    // The server keeps only http and https, so this can never
                    // open something that is not a page.
                    modifier = Modifier.clickable { runCatching { uriHandler.openUri(link) } },
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        state.stats?.let { StatRow(it) }

        Spacer(Modifier.height(14.dp))

        // Nobody follows themselves, so on your own page the button is the one
        // thing you can do here that somebody else cannot.
        if (state.isSelf) {
            OutlinedButton(onClick = onEdit) {
                Icon(TokIcons.Edit, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.tok_profile_edit))
            }
        } else if (state.following) {
            OutlinedButton(onClick = onFollow) {
                Text(stringResource(R.string.tok_unfollow))
            }
        } else {
            Button(onClick = onFollow) {
                Text(stringResource(R.string.tok_follow))
            }
        }
    }
}

@Composable
private fun StatRow(stats: ShortStatsDto) {
    Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        StatCell(stats.videos.toString(), stringResource(R.string.tok_creator_videos))
        StatCell(stats.followers.toString(), stringResource(R.string.tok_creator_followers))
        StatCell(stats.following.toString(), stringResource(R.string.tok_creator_following))
        StatCell(stats.likesReceived.toString(), stringResource(R.string.tok_creator_likes))
    }
}

@Composable
private fun StatCell(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
    }
}

/** One cover in a grid, with the number of views it has. */
@Composable
private fun ShortTile(short: ShortDto, onClick: () -> Unit) {
    Box(
        Modifier
            .aspectRatio(0.62f)
            .background(SurfaceOverlay)
            .clickable(onClick = onClick)
    ) {
        if (short.coverUrl.isNotBlank()) {
            AsyncImage(
                model = short.coverUrl,
                contentDescription = short.description.take(60),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            // A cover is best-effort: the frame is grabbed on the phone after
            // the video is already in the bucket, and a video whose cover
            // never made it is still a video. Without this the tile is a flat
            // rectangle, and a grid of them reads as an empty page rather than
            // as videos waiting to be tapped.
            Column(
                Modifier.fillMaxSize().padding(8.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    TokIcons.Videos,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )

                if (short.description.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        short.description.take(40),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 3,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        Row(
            Modifier.align(Alignment.BottomStart).padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                TokIcons.Play,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(3.dp))
            Text(
                short.viewCount.toString(),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
            )
        }

        if (!short.published) {
            // An unpublished video is only ever visible to its own creator, so
            // it needs to say why it is not in the feed.
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Icon(
                    TokIcons.EyeOff,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}

/* ── Search ──────────────────────────────────────────────────────────── */

@Composable
fun ShortSearchScreen(
    onBack: () -> Unit,
    onOpenTag: (String) -> Unit,
    onOpenSound: (Long) -> Unit,
    onOpenCreator: (Long) -> Unit,
    onOpenShort: (Long) -> Unit,
    viewModel: ShortSearchViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    OutlinedTextField(
                        value = state.query,
                        onValueChange = viewModel::setQuery,
                        placeholder = { Text(stringResource(R.string.tok_search_hint)) },
                        singleLine = true,
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(TokIcons.Back, stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            if (state.loading) {
                item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }

            // Before anything is typed the trending tags fill the screen, so
            // search opens on something to tap rather than on an empty box.
            if (!state.searched && state.trending.isNotEmpty()) {
                item { SectionLabel(stringResource(R.string.tok_trending)) }

                items(state.trending, key = { "trend-${it.key}" }) { tag ->
                    ListRow(
                        icon = TokIcons.Hashtag,
                        title = "#${tag.tag}",
                        subtitle = stringResource(R.string.tok_tag_videos, tag.count),
                        onClick = { onOpenTag(tag.tag) },
                    )
                }
            }

            if (state.results.creators.isNotEmpty()) {
                item { SectionLabel(stringResource(R.string.tok_search_creators)) }

                items(state.results.creators, key = { "user-${it.creator.id}" }) { row ->
                    ListRow(
                        avatar = row.creator.avatar,
                        title = row.creator.displayName.ifBlank { row.creator.username },
                        subtitle = "@${row.creator.username} · ${row.stats.videos}",
                        onClick = { onOpenCreator(row.creator.id) },
                    )
                }
            }

            if (state.results.tags.isNotEmpty()) {
                item { SectionLabel(stringResource(R.string.tok_search_tags)) }

                items(state.results.tags, key = { "tag-${it.key}" }) { tag ->
                    ListRow(
                        icon = TokIcons.Hashtag,
                        title = "#${tag.tag}",
                        subtitle = stringResource(R.string.tok_tag_videos, tag.count),
                        onClick = { onOpenTag(tag.tag) },
                    )
                }
            }

            if (state.results.sounds.isNotEmpty()) {
                item { SectionLabel(stringResource(R.string.tok_search_sounds)) }

                items(state.results.sounds, key = { "sound-${it.id}" }) { sound ->
                    ListRow(
                        avatar = sound.coverUrl,
                        icon = TokIcons.Music,
                        title = sound.title,
                        subtitle = sound.author,
                        onClick = { onOpenSound(sound.id) },
                    )
                }
            }

            if (state.results.videos.isNotEmpty()) {
                item { SectionLabel(stringResource(R.string.tok_search_videos)) }

                items(state.results.videos, key = { "video-${it.id}" }) { short ->
                    ListRow(
                        avatar = short.coverUrl,
                        title = short.description.take(60).ifBlank { short.slug },
                        subtitle = "@${short.creator.username}",
                        onClick = { onOpenShort(short.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = TextSecondary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
    )
}

@Composable
private fun ListRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    avatar: String = "",
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(SurfaceOverlay),
            Alignment.Center,
        ) {
            if (avatar.isNotBlank()) {
                AsyncImage(
                    model = avatar,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (icon != null) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1)
        }
    }
}

/* ── Uploading ───────────────────────────────────────────────────────── */

@Composable
fun ShortUploadScreen(
    onBack: () -> Unit,
    onUploaded: () -> Unit,
    /** A video the studio already made, so the picker step is skipped. */
    initialUri: String? = null,
    /** "Use this sound" and stitch, carried from the studio. */
    soundId: Long = 0L,
    stitchOf: Long = 0L,
    viewModel: ShortUploadViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    var prefilled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(initialUri) {
        if (!prefilled && !initialUri.isNullOrBlank()) {
            prefilled = true
            viewModel.setOrigin(soundId, stitchOf)
            viewModel.pick(Uri.parse(initialUri))
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let(viewModel::pick)
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }

    LaunchedEffect(state.done) { if (state.done) onUploaded() }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tok_upload)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(TokIcons.Back, stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedButton(
                onClick = { picker.launch("video/*") },
                enabled = !state.uploading,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(TokIcons.Videos, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.tok_upload_pick))
            }

            state.facts?.let { facts ->
                Text(
                    "${facts.filename} · ${facts.durationMs / 1000}s · ${facts.sizeBytes / 1024 / 1024} MB",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )

                if (facts.durationMs > 0) {
                    TrimRow(
                        durationMs = facts.durationMs,
                        startMs = state.trimStartMs,
                        endMs = state.trimEndMs,
                        enabled = !state.uploading,
                        onChange = viewModel::setTrim,
                    )
                }

                FitRow(
                    mode = state.fitMode,
                    enabled = !state.uploading,
                    onChange = viewModel::setFitMode,
                )
            }

            if (state.tooLong) {
                Text(
                    stringResource(R.string.tok_upload_too_long),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (state.tooLarge) {
                Text(
                    stringResource(R.string.tok_upload_too_large),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (state.emptyCut) {
                Text(
                    stringResource(R.string.tok_upload_empty_cut),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            OutlinedTextField(
                value = state.description,
                onValueChange = viewModel::setDescription,
                label = { Text(stringResource(R.string.tok_upload_description)) },
                supportingText = { Text(stringResource(R.string.tok_upload_description_hint)) },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = state.soundTitle,
                onValueChange = viewModel::setSoundTitle,
                label = { Text(stringResource(R.string.tok_upload_sound)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = state.adult, onCheckedChange = viewModel::setAdult)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.tok_upload_adult))
            }

            TokUploadOptions(state = state, viewModel = viewModel)

            if (state.uploading) {
                // Which half of the bar this is. Re-encoding is slower than it
                // looks and a bar that creeps with no explanation reads as a
                // stuck upload.
                Text(
                    stringResource(
                        if (state.progress < ShortsRepository.COMPRESS_SHARE) {
                            R.string.tok_upload_compressing
                        } else {
                            R.string.tok_upload_sending
                        }
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )

                LinearProgressIndicator(
                    progress = { state.progress },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Button(
                onClick = viewModel::send,
                enabled = state.canSend,
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                Text(stringResource(R.string.tok_upload_send))
            }
        }
    }
}

/**
 * The cut, as two handles over the video's length.
 *
 * Optional in the sense that matters: leaving it alone keeps the whole video
 * and skips the re-encode entirely, so nobody pays for a feature they did not
 * use. Moving either handle is what turns the trim on.
 *
 * There is no frame preview behind it. Decoding thumbnails across a video the
 * phone has not finished reading is a second, slower pipeline, and a clip of
 * this length is one somebody just recorded and already knows the shape of.
 */
@Composable
private fun TrimRow(
    durationMs: Long,
    startMs: Long,
    endMs: Long,
    enabled: Boolean,
    onChange: (Long, Long) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.tok_upload_trim), style = MaterialTheme.typography.bodyMedium)

            Text(
                "${clock(startMs)} – ${clock(endMs)} · ${(endMs - startMs) / 1000}s",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        }

        // Seconds rather than milliseconds: a Float carries about seven
        // significant digits, and a three-minute video in milliseconds is
        // already six of them.
        RangeSlider(
            value = (startMs / 1000f)..(endMs / 1000f),
            onValueChange = { range ->
                onChange((range.start * 1000).toLong(), (range.endInclusive * 1000).toLong())
            },
            valueRange = 0f..(durationMs / 1000f),
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * How the video should meet the edge of the screen.
 *
 * The default keeps the whole frame, which is the choice that cannot lose
 * anything: a horizontal video gets bars above and below rather than having
 * its sides cut off. Filling the screen is offered because a video shot to be
 * watched full-bleed should be, and because the alternative — deciding for the
 * uploader — is how half a picture goes missing.
 *
 * Neither choice touches the pixels. It is stored beside the video and applied
 * when it is played, so changing your mind costs nothing.
 */
@Composable
private fun FitRow(
    mode: String,
    enabled: Boolean,
    onChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.tok_upload_fit), style = MaterialTheme.typography.bodyMedium)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = mode == ShortsRepository.FIT_ORIGINAL,
                onClick = { onChange(ShortsRepository.FIT_ORIGINAL) },
                enabled = enabled,
                label = { Text(stringResource(R.string.tok_upload_fit_original)) },
            )

            FilterChip(
                selected = mode == ShortsRepository.FIT_FILL,
                onClick = { onChange(ShortsRepository.FIT_FILL) },
                enabled = enabled,
                label = { Text(stringResource(R.string.tok_upload_fit_fill)) },
            )
        }

        Text(
            stringResource(
                if (mode == ShortsRepository.FIT_FILL) {
                    R.string.tok_upload_fit_fill_hint
                } else {
                    R.string.tok_upload_fit_original_hint
                }
            ),
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
        )
    }
}

/** `0:07`, which is how long a short video is read. */
private fun clock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)

    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}

/* ── The bell ────────────────────────────────────────────────────────── */

/**
 * Who followed you, who liked something, who said something.
 *
 * Opening it is what marks it read, so there is nothing to tap to clear the
 * badge: looking at the list is the whole of the gesture.
 */
@Composable
fun ShortNotificationsScreen(
    onBack: () -> Unit,
    onOpenCreator: (Long) -> Unit,
    viewModel: ShortNotificationsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.loading) {
        if (!state.loading) viewModel.markSeen()
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tok_notifications)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(TokIcons.Back, stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                state.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                    CircularProgressIndicator()
                }

                state.items.isEmpty() -> EmptyState(
                    message = stringResource(R.string.tok_notifications_empty),
                    modifier = Modifier.fillMaxSize(),
                )

                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(state.items, key = { "${it.kind}-${it.actor.id}-${it.shortId}-${it.createdAt}" }) { note ->
                        NotificationRow(note = note, onClick = { onOpenCreator(note.actor.id) })
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationRow(note: ShortNotificationDto, onClick: () -> Unit) {
    val who = note.actor.displayName.ifBlank { note.actor.username }

    Row(
        Modifier
            .fillMaxWidth()
            // Unread is a wash rather than a dot: the whole row reads as new,
            // and there is nothing extra to find with a thumb.
            .background(if (note.unread) SurfaceOverlay else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = note.actor.avatar,
            contentDescription = who,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(42.dp).clip(CircleShape).background(SurfaceOverlay),
        )

        Spacer(Modifier.width(12.dp))

        Column(Modifier.weight(1f)) {
            Text(
                stringResource(
                    when (note.kind) {
                        ShortsRepository.NOTE_FOLLOW -> R.string.tok_note_follow
                        ShortsRepository.NOTE_LIKE -> R.string.tok_note_like
                        else -> R.string.tok_note_comment
                    },
                    who,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )

            if (note.body.isNotBlank()) {
                Text(
                    note.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                )
            }
        }

        if (note.unread) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
        }
    }
}

/* ── Editing your own AnimehTok profile ──────────────────────────────── */

@Composable
fun ShortProfileScreen(
    onBack: () -> Unit,
    viewModel: ShortProfileViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.saved) { if (state.saved) onBack() }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tok_profile_edit)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(TokIcons.Back, stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        if (state.loading) {
            Box(Modifier.padding(padding).fillMaxSize(), Alignment.Center) {
                CircularProgressIndicator()
            }

            return@Scaffold
        }

        Column(
            Modifier.padding(padding).fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedTextField(
                value = state.bio,
                onValueChange = viewModel::setBio,
                label = { Text(stringResource(R.string.tok_profile_bio)) },
                supportingText = { Text("${state.bio.length} / 300") },
                minLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = state.link,
                onValueChange = viewModel::setLink,
                label = { Text(stringResource(R.string.tok_profile_link)) },
                supportingText = { Text(stringResource(R.string.tok_profile_link_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = viewModel::save,
                enabled = !state.saving,
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                Text(stringResource(R.string.save))
            }
        }
    }
}

/* ── The profile block ───────────────────────────────────────────────── */

/**
 * The AnimehTok numbers on the profile.
 *
 * Its own card beside the anime and manga ones. Nothing here is watch time and
 * nothing here is worth a point, which is exactly why it is a separate card
 * rather than three more rows in the existing one.
 */
@Composable
fun ShortsProfileCard(
    onOpenFeed: () -> Unit,
    onOpenMine: () -> Unit,
    onEditProfile: () -> Unit,
    viewModel: ShortMineViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(TokIcons.Clapper, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.tok_stats_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                // The AnimehTok profile is edited from the AnimehTok card, not
                // from the account's own settings: what somebody writes for a
                // short-video audience is a separate thing from their account.
                IconButton(onClick = onEditProfile, modifier = Modifier.size(34.dp)) {
                    Icon(
                        TokIcons.Edit,
                        stringResource(R.string.tok_profile_edit),
                        modifier = Modifier.size(18.dp),
                    )
                }

                TextButton(onClick = onOpenFeed) { Text(stringResource(R.string.tok_for_you)) }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                StatCell(state.stats.videos.toString(), stringResource(R.string.tok_stats_videos))
                StatCell(state.stats.likesReceived.toString(), stringResource(R.string.tok_stats_likes))
                StatCell(state.stats.views.toString(), stringResource(R.string.tok_stats_views))
                StatCell(state.stats.followers.toString(), stringResource(R.string.tok_creator_followers))
            }

            if (state.mine.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(state.mine.take(8), key = { it.id }) { short ->
                        AsyncImage(
                            model = short.coverUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(width = 58.dp, height = 92.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(SurfaceOverlay)
                                .clickable(onClick = onOpenMine),
                        )
                    }
                }
            }
        }
    }
}

/**
 * The offer that appears when the Home tab is tapped while already on Home.
 *
 * A sheet rather than a sixth tab, because AnimehTok is a mode: somebody who
 * never wants it should not have it in front of them every time they open the
 * app, and somebody who does wants it one tap from where they already are.
 */
@Composable
fun ShortsModeSheet(onDismiss: () -> Unit, onEnter: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(TokIcons.Clapper, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(R.string.tok_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            }

            Text(
                stringResource(R.string.tok_enter_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )

            Button(
                onClick = onEnter,
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                Text(stringResource(R.string.tok_enter))
            }

            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.tok_stay))
            }
        }
    }
}


/**
 * Who may watch, what others may do with it, the words over the cover and
 * when it goes out.
 */
@Composable
private fun TokUploadOptions(state: ShortUploadState, viewModel: ShortUploadViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.tok_upload_who), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                ShortsRepository.PRIVACY_EVERYONE to R.string.tok_privacy_everyone,
                ShortsRepository.PRIVACY_FRIENDS to R.string.tok_privacy_friends,
                ShortsRepository.PRIVACY_SELF to R.string.tok_privacy_self,
            ).forEach { (value, label) ->
                FilterChip(
                    selected = state.privacy == value,
                    onClick = { viewModel.setPrivacy(value) },
                    label = { Text(stringResource(label)) },
                )
            }
        }
        if (state.privacy == ShortsRepository.PRIVACY_FRIENDS) {
            Text(stringResource(R.string.tok_privacy_friends_hint), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }

        UploadSwitch(R.string.tok_upload_allow_comments, state.allowComments, viewModel::setAllowComments)
        UploadSwitch(R.string.tok_upload_allow_stitch, state.allowStitch, viewModel::setAllowStitch)
        UploadSwitch(R.string.tok_upload_allow_download, state.allowDownload, viewModel::setAllowDownload)

        OutlinedTextField(
            value = state.coverText,
            onValueChange = viewModel::setCoverText,
            label = { Text(stringResource(R.string.tok_upload_cover_text)) },
            supportingText = { Text("${state.coverText.length}/$COVER_TEXT_MAX") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Text(stringResource(R.string.tok_upload_schedule), style = MaterialTheme.typography.titleSmall)
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChip(
                    selected = state.scheduleAtMs == null,
                    onClick = { viewModel.setSchedule(null) },
                    label = { Text(stringResource(R.string.tok_upload_schedule_now)) },
                )
            }
            items(TOK_SCHEDULE_PRESETS_H.size) { index ->
                val hours = TOK_SCHEDULE_PRESETS_H[index]
                val chosen = state.scheduleAtMs
                // Selected when the stored time is this preset's, to the minute it was picked.
                var pickedFor by remember { mutableStateOf<Long?>(null) }
                FilterChip(
                    selected = chosen != null && chosen == pickedFor,
                    onClick = {
                        val at = System.currentTimeMillis() + hours * 3_600_000L
                        pickedFor = at
                        viewModel.setSchedule(at)
                    },
                    label = { Text(stringResource(R.string.tok_upload_schedule_in_hours, hours)) },
                )
            }
        }
        state.scheduleAtMs?.let { at ->
            Text(
                stringResource(
                    R.string.tok_upload_schedule_at,
                    java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
                        .format(java.util.Date(at)),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        }
    }
}

@Composable
private fun UploadSwitch(label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = checked, onCheckedChange = onChange)
        Spacer(Modifier.width(12.dp))
        Text(stringResource(label))
    }
}
