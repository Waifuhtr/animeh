package com.animeh.app.ui.screens.shorts.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Drafts
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.animeh.app.R
import com.animeh.app.data.remote.dto.ShortCollectionDto
import com.animeh.app.data.remote.dto.ShortDto
import com.animeh.app.data.remote.dto.ShortPlaylistDto
import com.animeh.app.data.remote.dto.ShortStatsDto
import com.animeh.app.ui.components.OnResumed
import com.animeh.app.ui.screens.shorts.TokFeedHandoff
import com.animeh.app.ui.screens.shorts.TokIcons
import com.animeh.app.ui.screens.shorts.theme.TokColors

@Composable
fun TokProfileScreen(
    userId: Long,
    isSelfTab: Boolean,
    onBack: () -> Unit,
    onOpenList: () -> Unit,
    onEditProfile: () -> Unit,
    onOpenCollection: (Long) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDrafts: () -> Unit,
    onFollowList: (userId: Long) -> Unit = {},
    viewModel: TokProfileViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val gridState = rememberLazyGridState()

    var overflowOpen by remember { mutableStateOf(false) }
    var confirmBlockOpen by remember { mutableStateOf(false) }
    var pinMenuTarget by remember { mutableStateOf<ShortDto?>(null) }
    var createCollectionOpen by remember { mutableStateOf(false) }

    LaunchedEffect(userId) {
        if (userId > 0L) viewModel.bind(userId)
    }

    OnResumed(viewModel::onResumed)

    val pinLimitMsg = stringResource(R.string.tok_profile_pin_limit)
    val pinnedMsg = stringResource(R.string.tok_profile_pinned_done)
    val unpinnedMsg = stringResource(R.string.tok_profile_unpinned_done)
    val blockedMsg = stringResource(R.string.tok_profile_blocked_done)
    val unblockedMsg = stringResource(R.string.tok_profile_unblocked_done)

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }
    LaunchedEffect(state.pinLimitReachedEvent) {
        if (state.pinLimitReachedEvent) {
            snackbar.showSnackbar(pinLimitMsg)
            viewModel.pinLimitShown()
        }
    }
    LaunchedEffect(state.pinUpdatedEvent) {
        state.pinUpdatedEvent?.let { pinned ->
            snackbar.showSnackbar(if (pinned) pinnedMsg else unpinnedMsg)
            viewModel.pinUpdatedShown()
        }
    }
    LaunchedEffect(state.blockUpdatedEvent) {
        state.blockUpdatedEvent?.let { blocked ->
            snackbar.showSnackbar(if (blocked) blockedMsg else unblockedMsg)
            viewModel.blockUpdatedShown()
        }
    }

    val activeGrid = state.gridFor(state.selectedTab)
    LaunchedEffect(gridState, state.selectedTab, activeGrid.items.size) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { lastIndex ->
                if (
                    state.selectedTab != TokProfileTab.FAVORITES &&
                    shouldLoadNextPage(
                        lastVisibleIndex = lastIndex,
                        itemCount = activeGrid.items.size,
                        loading = activeGrid.loading,
                        appending = activeGrid.appending,
                        endReached = activeGrid.endReached,
                    )
                ) {
                    viewModel.loadMore()
                }
            }
    }

    val headerTitle = state.creator?.let { c -> c.displayName.ifBlank { c.username } }
        ?: stringResource(R.string.tok_profile_title)

    Scaffold(
        containerColor = Color.Black,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White,
                ),
                title = {
                    Text(
                        text = headerTitle,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    if (!isSelfTab) {
                        IconButton(onClick = onBack) {
                            Icon(TokIcons.Back, contentDescription = stringResource(R.string.tok_common_back))
                        }
                    }
                },
                actions = {
                    if (state.isSelf) {
                        IconButton(onClick = onOpenDrafts) {
                            Icon(
                                imageVector = Icons.Default.Drafts,
                                contentDescription = stringResource(R.string.tok_profile_drafts),
                                tint = Color.White,
                            )
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = stringResource(R.string.tok_profile_settings),
                                tint = Color.White,
                            )
                        }
                    } else if (state.creator != null) {
                        Box {
                            IconButton(onClick = { overflowOpen = true }) {
                                Icon(
                                    imageVector = Icons.Default.MoreHoriz,
                                    contentDescription = stringResource(R.string.tok_profile_more),
                                    tint = Color.White,
                                )
                            }
                            DropdownMenu(
                                expanded = overflowOpen,
                                onDismissRequest = { overflowOpen = false },
                                containerColor = TokColors.Sheet,
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = stringResource(
                                                if (state.blocked) R.string.tok_profile_unblock else R.string.tok_profile_block,
                                            ),
                                            color = if (state.blocked) Color.White else TokColors.Red,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Block,
                                            contentDescription = null,
                                            tint = if (state.blocked) Color.White else TokColors.Red,
                                        )
                                    },
                                    onClick = {
                                        overflowOpen = false
                                        if (state.blocked) {
                                            viewModel.toggleBlock()
                                        } else {
                                            confirmBlockOpen = true
                                        }
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(Color.Black),
        ) {
            if (state.loadingHeader) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = TokColors.Red)
                }
                return@Box
            }

            if (state.headerFailed && state.creator == null) {
                TokEmptyMessage(
                    message = stringResource(R.string.tok_profile_load_failed),
                    actionLabel = stringResource(R.string.tok_common_retry),
                    onAction = viewModel::refresh,
                    modifier = Modifier.align(Alignment.Center),
                )
                return@Box
            }

            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(1.5.dp),
                verticalArrangement = Arrangement.spacedBy(1.5.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                fullWidth {
                    ProfileHeaderBlock(
                        state = state,
                        onEditProfile = onEditProfile,
                        onToggleFollow = viewModel::toggleFollow,
                        onFollowList = { onFollowList(state.userId) },
                    )
                }

                fullWidth {
                    ProfileTabRow(
                        tabs = state.visibleTabs,
                        selected = state.selectedTab,
                        onSelect = viewModel::selectTab,
                    )
                }

                if (state.selectedTab == TokProfileTab.VIDEOS && state.playlists.isNotEmpty()) {
                    fullWidth {
                        PlaylistChipRow(
                            playlists = state.playlists,
                            onOpenPlaylist = onOpenPlaylist,
                        )
                    }
                }

                when (state.selectedTab) {
                    TokProfileTab.FAVORITES -> {
                        favoritesSection(
                            isSelf = state.isSelf,
                            loading = state.collectionsLoading,
                            collections = state.collections,
                            onOpenCollection = onOpenCollection,
                            onCreateCollection = { createCollectionOpen = true },
                        )
                    }

                    else -> {
                        videoTabGridSection(
                            tab = state.selectedTab,
                            isSelf = state.isSelf,
                            grid = activeGrid,
                            onRetry = viewModel::refresh,
                            onTapVideo = { index ->
                                TokFeedHandoff.put(activeGrid.items, index)
                                onOpenList()
                            },
                            onLongPressVideo = { short ->
                                if (state.isSelf && state.selectedTab == TokProfileTab.VIDEOS) {
                                    pinMenuTarget = short
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (confirmBlockOpen) {
        AlertDialog(
            onDismissRequest = { confirmBlockOpen = false },
            containerColor = TokColors.Sheet,
            title = {
                Text(
                    text = stringResource(R.string.tok_profile_block_confirm_title),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.tok_profile_block_confirm_body),
                    color = TokColors.Muted,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmBlockOpen = false
                        viewModel.toggleBlock()
                    },
                ) {
                    Text(stringResource(R.string.tok_profile_block), color = TokColors.Red, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmBlockOpen = false }) {
                    Text(stringResource(R.string.tok_studio_cancel), color = Color.White)
                }
            },
        )
    }

    pinMenuTarget?.let { target ->
        ModalBottomSheet(
            onDismissRequest = { pinMenuTarget = null },
            containerColor = TokColors.Sheet,
            contentColor = Color.White,
            shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
            ) {
                Text(
                    text = stringResource(R.string.tok_profile_video_actions),
                    color = TokColors.Muted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                HorizontalDivider(color = TokColors.Divider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            pinMenuTarget = null
                            viewModel.togglePin(target)
                        }
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.PushPin,
                        contentDescription = null,
                        tint = if (target.pinned) TokColors.Red else Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(14.dp))
                    Text(
                        text = stringResource(
                            if (target.pinned) R.string.tok_profile_unpin else R.string.tok_profile_pin,
                        ),
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }

    if (createCollectionOpen) {
        CreateCollectionDialog(
            onDismiss = { createCollectionOpen = false },
            onCreate = { name, isPublic ->
                createCollectionOpen = false
                viewModel.createCollection(name, isPublic)
            },
        )
    }
}

@Composable
private fun ProfileHeaderBlock(
    state: TokProfileUiState,
    onEditProfile: () -> Unit,
    onToggleFollow: () -> Unit,
    onFollowList: () -> Unit,
) {
    val creator = state.creator ?: return
    val uriHandler = LocalUriHandler.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (creator.avatar.isNotBlank()) {
            AsyncImage(
                model = creator.avatar,
                contentDescription = creator.displayName.ifBlank { creator.username },
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(TokColors.Sheet)
                    .border(1.5.dp, Color.White.copy(alpha = 0.2f), CircleShape),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(TokColors.Sheet)
                    .border(1.5.dp, Color.White.copy(alpha = 0.2f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(TokIcons.Profile, null, tint = TokColors.Muted, modifier = Modifier.size(44.dp))
            }
        }

        Spacer(Modifier.height(10.dp))

        Text(
            text = "@${creator.username}",
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )

        Spacer(Modifier.height(14.dp))

        ProfileStatsRow(stats = state.stats, onFollowList = onFollowList)

        Spacer(Modifier.height(16.dp))

        if (state.isSelf) {
            OutlinedButton(
                onClick = onEditProfile,
                shape = RoundedCornerShape(6.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = TokColors.Sheet,
                    contentColor = Color.White,
                ),
                border = androidx.compose.foundation.BorderStroke(1.dp, TokColors.Divider),
                modifier = Modifier.height(40.dp),
            ) {
                Icon(TokIcons.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.tok_profile_edit), fontWeight = FontWeight.SemiBold)
            }
        } else {
            if (state.following) {
                OutlinedButton(
                    onClick = onToggleFollow,
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = TokColors.Sheet,
                        contentColor = Color.White,
                    ),
                    border = androidx.compose.foundation.BorderStroke(1.dp, TokColors.Divider),
                    modifier = Modifier
                        .width(156.dp)
                        .height(42.dp),
                ) {
                    Text(stringResource(R.string.tok_profile_following_btn), fontWeight = FontWeight.SemiBold)
                }
            } else {
                Button(
                    onClick = onToggleFollow,
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TokColors.Red,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier
                        .width(156.dp)
                        .height(42.dp),
                ) {
                    Text(stringResource(R.string.tok_follow), fontWeight = FontWeight.Bold)
                }
            }
        }

        if (creator.bio.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = creator.bio,
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 14.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Center,
            )
        }

        if (creator.link.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { runCatching { uriHandler.openUri(creator.link) } }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(TokIcons.Link, contentDescription = null, tint = TokColors.Cyan, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text(
                    text = creator.link.substringAfter("://"),
                    color = TokColors.Cyan,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ProfileStatsRow(
    stats: ShortStatsDto,
    onFollowList: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProfileStatCell(
            value = formatTokCount(stats.following.toLong()),
            label = stringResource(R.string.tok_creator_following),
            onClick = onFollowList,
        )
        ProfileStatCell(
            value = formatTokCount(stats.followers.toLong()),
            label = stringResource(R.string.tok_creator_followers),
            onClick = onFollowList,
        )
        ProfileStatCell(
            value = formatTokCount(stats.likesReceived),
            label = stringResource(R.string.tok_creator_likes),
            onClick = null,
        )
    }
}

@Composable
private fun ProfileStatCell(
    value: String,
    label: String,
    onClick: (() -> Unit)?,
) {
    Column(
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = label,
            color = TokColors.Muted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun ProfileTabRow(
    tabs: List<TokProfileTab>,
    selected: TokProfileTab,
    onSelect: (TokProfileTab) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color = TokColors.Divider)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                val active = tab == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clickable { onSelect(tab) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = profileTabIcon(tab),
                        contentDescription = stringResource(profileTabLabel(tab)),
                        tint = if (active) Color.White else TokColors.Muted,
                        modifier = Modifier.size(21.dp),
                    )
                    if (active) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .size(width = 28.dp, height = 3.dp)
                                .background(Color.White, RoundedCornerShape(1.5.dp)),
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = TokColors.Divider)
    }
}

private fun profileTabIcon(tab: TokProfileTab): ImageVector = when (tab) {
    TokProfileTab.VIDEOS -> TokIcons.Videos
    TokProfileTab.PRIVATE -> Icons.Default.Lock
    TokProfileTab.REPOSTS -> TokIcons.Repost
    TokProfileTab.FAVORITES -> TokIcons.Bookmark
    TokProfileTab.LIKED -> TokIcons.HeartOutline
}

private fun profileTabLabel(tab: TokProfileTab): Int = when (tab) {
    TokProfileTab.VIDEOS -> R.string.tok_profile_tab_videos
    TokProfileTab.PRIVATE -> R.string.tok_profile_tab_private
    TokProfileTab.REPOSTS -> R.string.tok_profile_tab_reposts
    TokProfileTab.FAVORITES -> R.string.tok_profile_tab_favorites
    TokProfileTab.LIKED -> R.string.tok_profile_tab_liked
}

@Composable
private fun PlaylistChipRow(
    playlists: List<ShortPlaylistDto>,
    onOpenPlaylist: (Long) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        items(playlists, key = { it.id }) { playlist ->
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(TokColors.Sheet)
                    .border(1.dp, TokColors.Divider, RoundedCornerShape(8.dp))
                    .clickable { onOpenPlaylist(playlist.id) }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                    contentDescription = null,
                    tint = TokColors.Cyan,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = playlist.name,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (playlist.itemCount > 0) {
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "· ${playlist.itemCount}",
                        color = TokColors.Muted,
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

private fun LazyGridScope.favoritesSection(
    isSelf: Boolean,
    loading: Boolean,
    collections: List<ShortCollectionDto>,
    onOpenCollection: (Long) -> Unit,
    onCreateCollection: () -> Unit,
) {
    if (isSelf) {
        fullWidth {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onCreateCollection)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(TokColors.Sheet)
                        .border(1.dp, TokColors.Divider, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(TokIcons.Plus, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.tok_collection_new),
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }

    if (loading && collections.isEmpty()) {
        fullWidth {
            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = TokColors.Red)
            }
        }
        return
    }

    if (collections.isEmpty()) {
        fullWidth {
            TokEmptyMessage(message = stringResource(R.string.tok_profile_empty_favorites))
        }
        return
    }

    items(collections, key = { "col-${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { collection ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenCollection(collection.id) }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(TokColors.Sheet),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.CollectionsBookmark,
                    contentDescription = null,
                    tint = TokColors.Saved,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = collection.name,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.tok_collection_count, collection.itemCount),
                    color = TokColors.Muted,
                    fontSize = 12.sp,
                )
            }
            if (!collection.isPublic) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = stringResource(R.string.tok_collection_private),
                    tint = TokColors.Muted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

private fun LazyGridScope.videoTabGridSection(
    tab: TokProfileTab,
    isSelf: Boolean,
    grid: TokTabGridState,
    onRetry: () -> Unit,
    onTapVideo: (Int) -> Unit,
    onLongPressVideo: (ShortDto) -> Unit,
) {
    if (grid.loading && grid.items.isEmpty()) {
        fullWidth {
            Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = TokColors.Red)
            }
        }
        return
    }

    if (grid.items.isEmpty()) {
        fullWidth {
            if (grid.failed) {
                TokEmptyMessage(
                    message = stringResource(R.string.tok_common_load_failed),
                    actionLabel = stringResource(R.string.tok_common_retry),
                    onAction = onRetry,
                )
            } else {
                val emptyRes = when (tab) {
                    TokProfileTab.VIDEOS -> R.string.tok_profile_empty_videos
                    TokProfileTab.PRIVATE -> R.string.tok_profile_empty_private
                    TokProfileTab.REPOSTS -> R.string.tok_profile_empty_reposts
                    TokProfileTab.LIKED -> R.string.tok_profile_empty_liked
                    TokProfileTab.FAVORITES -> R.string.tok_profile_empty_favorites
                }
                TokEmptyMessage(message = stringResource(emptyRes))
            }
        }
        return
    }

    itemsIndexed(grid.items, key = { _, item -> "${tab.name}-${item.id}" }) { index, short ->
        TokVideoCoverTile(
            short = short,
            showPinnedBadge = tab == TokProfileTab.VIDEOS,
            onClick = { onTapVideo(index) },
            onLongClick = if (isSelf && tab == TokProfileTab.VIDEOS) {
                { onLongPressVideo(short) }
            } else {
                null
            },
        )
    }

    if (grid.appending) {
        fullWidth {
            Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = TokColors.Red, modifier = Modifier.size(24.dp))
            }
        }
    }
}

@Composable
internal fun CreateCollectionDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, isPublic: Boolean) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var isPublic by remember { mutableStateOf(false) }
    val error = validateCollectionName(name)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = TokColors.Sheet,
        title = {
            Text(
                text = stringResource(R.string.tok_collection_new),
                color = Color.White,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(COLLECTION_NAME_MAX_LENGTH) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.tok_collection_name_label), color = TokColors.Muted) },
                    supportingText = {
                        Text(
                            text = "${name.trim().length} / $COLLECTION_NAME_MAX_LENGTH",
                            color = TokColors.Muted,
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = TokColors.Red,
                        unfocusedBorderColor = TokColors.Divider,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(stringResource(R.string.tok_collection_public), color = Color.White, fontSize = 14.sp)
                    Switch(
                        checked = isPublic,
                        onCheckedChange = { isPublic = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = TokColors.Red,
                        ),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(name.trim(), isPublic) },
                enabled = error == CollectionNameError.NONE,
            ) {
                Text(stringResource(R.string.tok_common_create), color = TokColors.Red, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.tok_studio_cancel), color = Color.White)
            }
        },
    )
}

private fun LazyGridScope.fullWidth(content: @Composable () -> Unit) {
    item(span = { GridItemSpan(maxLineSpan) }, contentType = "full") { content() }
}
