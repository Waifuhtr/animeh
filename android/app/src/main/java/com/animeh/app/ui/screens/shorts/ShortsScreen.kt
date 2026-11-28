@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.animeh.app.ui.screens.shorts

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.animeh.app.R
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.withLink
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.animeh.app.ui.screens.shorts.feed.TokCommentsSheet
import com.animeh.app.ui.screens.shorts.feed.TokGesture
import com.animeh.app.ui.screens.shorts.feed.TokGestureArbiter
import com.animeh.app.ui.screens.shorts.feed.TokLongPressSheet
import com.animeh.app.ui.screens.shorts.feed.TokReportSheet
import com.animeh.app.ui.screens.shorts.profile.TokSaveToCollectionSheet
import com.animeh.app.ui.screens.shorts.feed.TokMenuRow
import com.animeh.app.ui.screens.shorts.feed.TokMenuAction
import com.animeh.app.ui.screens.shorts.feed.GhostVideoScreen
import com.animeh.app.ui.screens.shorts.feed.shortLink
import com.animeh.app.ui.screens.shorts.feed.collapseCaption
import com.animeh.app.ui.screens.shorts.feed.nextPageOnEnded
import com.animeh.app.ui.screens.shorts.feed.shouldShowProgress
import com.animeh.app.ui.screens.shorts.feed.tokAgo
import com.animeh.app.ui.screens.shorts.theme.TokColors
import com.animeh.app.ui.screens.shorts.theme.TokDims
import com.animeh.app.data.remote.dto.ShortCommentDto
import com.animeh.app.data.remote.dto.ShortDto
import com.animeh.app.data.repository.ShortsRepository
import com.animeh.app.ui.components.EmptyState
import com.animeh.app.ui.components.ErrorState
import com.animeh.app.ui.theme.AccentPrimary
import com.animeh.app.ui.theme.StatusError
import com.animeh.app.ui.theme.TextMuted
import com.animeh.app.ui.theme.TextSecondary

/**
 * AnimehTok's feed.
 *
 * One video per page, swiped vertically, over one engine holding the whole page
 * list as a playlist — one player rather than one per page, because a phone has
 * a small number of hardware decoders and somebody flicking through twenty
 * videos a minute would exhaust them.
 *
 * How quickly a swipe reaches its first frame is decided entirely in
 * [ShortsPlayer]; the reasoning lives there, next to the numbers.
 */
@Composable
fun ShortsScreen(
    onBack: () -> Unit,
    onOpenTag: (String) -> Unit,
    onOpenSound: (Long) -> Unit,
    onOpenCreator: (Long) -> Unit,
    onSearch: () -> Unit,
    onExplore: () -> Unit = onSearch,
    /** Bumped by the shell when Home is pressed while already on Home. */
    homeReselect: Int = 0,
    /** When set, the feed is pinned to this tab and the tab row is hidden. */
    fixedTab: String? = null,
    /** A /tok/ link whose video is gone: where "Akışa dön" goes. */
    onGhostFeed: () -> Unit = onBack,
    /** "Stitch" in the long-press menu: open the studio on this video. */
    onStitch: ((Long) -> Unit)? = null,
    viewModel: ShortsViewModel = hiltViewModel(),
) {
    // The app's own client, so media reuses the pool and the TLS session the
    // feed request itself just opened rather than starting from nothing.
    val httpClient = viewModel.httpClient
    val state by viewModel.state.collectAsStateWithLifecycle()
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // Everything about how fast a swipe reaches its first frame is in here.
    val engine = remember(httpClient) { ShortsPlayer(context, httpClient) }

    DisposableEffect(engine) {
        onDispose { engine.release() }
    }

    LaunchedEffect(fixedTab) {
        if (fixedTab != null && state.tab != fixedTab) viewModel.setTab(fixedTab)
    }

    // Leaving the app — home button, a call, the screen going off — stops the
    // sound with the picture. Coming back resumes only what was playing, so a
    // video the viewer paused stays paused.
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, engine) {
        var resumeOnReturn = false
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> {
                    resumeOnReturn = engine.exo.playWhenReady
                    engine.exo.playWhenReady = false
                    viewModel.flushWatchEvents()
                }
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    if (resumeOnReturn) engine.exo.playWhenReady = true
                    resumeOnReturn = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val pagerState = rememberPagerState(initialPage = state.startPage, pageCount = { state.items.size })
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current

    // Speed and data saver follow the long-press menu's settings.
    LaunchedEffect(engine, playback.speed) { engine.setSpeed(playback.speed) }
    LaunchedEffect(engine, playback.dataSaver) { engine.setDataSaver(playback.dataSaver) }

    // Auto-scroll: the end of a video moves the pager on instead of looping.
    val currentPlayback by rememberUpdatedState(playback)
    DisposableEffect(engine, pagerState) {
        engine.onEnded = {
            nextPageOnEnded(currentPlayback, pagerState.currentPage, pagerState.pageCount)?.let { next ->
                scope.launch { pagerState.animateScrollToPage(next) }
            }
        }
        onDispose { engine.onEnded = null }
    }
    LaunchedEffect(engine, playback.autoScroll) { engine.autoAdvance = playback.autoScroll }

    // Home pressed again while on Home: back to the top, fresh list.
    LaunchedEffect(homeReselect) {
        if (homeReselect > 0) {
            if (pagerState.pageCount > 0) pagerState.scrollToPage(0)
            viewModel.refresh()
        }
    }

    // The playlist follows the list. Keyed on the ids rather than the whole
    // list because a like arrives as a new ShortDto for one row, and rebuilding
    // the playlist for that would restart the video under the viewer's thumb.
    val ids = remember(state.items) { state.items.map { it.id } }

    LaunchedEffect(ids, state.tab) {
        engine.setFeed(state.items.map { it.videoUrl }, pagerState.currentPage)
    }

    // Which video the pager is on, so leaving it can be written down as a
    // watch event (plan C1) — read from the player before it moves on.
    val watching = remember { longArrayOf(0L) }

    LaunchedEffect(pagerState.currentPage, ids) {
        val page = pagerState.currentPage
        val nowId = state.items.getOrNull(page)?.id ?: 0L

        if (watching[0] != 0L && watching[0] != nowId) {
            val (watchedMs, durationMs) = engine.watchedNow()
            viewModel.recordWatch(watching[0], watchedMs, durationMs, engine.loops)
        }
        watching[0] = nowId

        engine.playPage(page)

        // The ones after this one, pulled down while this one plays.
        engine.warm(state.items.drop(page + 1).map { it.videoUrl })

        // And their covers, which are what the next page shows until its
        // first frame lands.
        state.items.drop(page + 1).take(COVER_PREFETCH).forEach { next ->
            if (next.coverUrl.isNotBlank()) {
                context.imageLoader.enqueue(
                    ImageRequest.Builder(context).data(next.coverUrl).build()
                )
            }
        }

        state.items.getOrNull(page)?.let { viewModel.watched(it.id) }
        viewModel.loadMoreIfNeeded(page)
    }

    // Why nothing is playing, when nothing is playing.
    val playbackError by engine.failure.collectAsStateWithLifecycle()

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }

    var commentsFor by remember { mutableStateOf<ShortDto?>(null) }
    var menuFor by remember { mutableStateOf<ShortDto?>(null) }
    var confirmDelete by remember { mutableStateOf<ShortDto?>(null) }
    var reportFor by remember { mutableStateOf<ShortDto?>(null) }
    var collectionFor by remember { mutableStateOf<ShortDto?>(null) }
    // Clean screen is per video and forgotten when the feed is left.
    var cleanIds by remember { mutableStateOf(emptySet<Long>()) }
    // A held edge (2x) or a scrub keeps the pager from moving under the thumb.
    var pagerLocked by remember { mutableStateOf(false) }

    // The menu pauses the video while it is up and resumes it after — but
    // only if it was playing when the menu opened.
    LaunchedEffect(menuFor != null) {
        if (menuFor != null) {
            val wasPlaying = engine.exo.playWhenReady
            engine.exo.playWhenReady = false
            try {
                snapshotFlow { menuFor }.first { it == null }
            } finally {
                if (wasPlaying) engine.exo.playWhenReady = true
            }
        }
    }

    val failure = state.error
    val currentClean = state.items.getOrNull(pagerState.currentPage)?.id in cleanIds

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = Color.Black,
        contentWindowInsets = WindowInsets.statusBars,
    ) { padding ->
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            when {
                state.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                    CircularProgressIndicator(color = Color.White)
                }

                state.notFound -> GhostVideoScreen(onFeed = onGhostFeed)

                failure != null -> ErrorState(
                    error = failure,
                    onRetry = viewModel::retry,
                    modifier = Modifier.fillMaxSize(),
                )

                state.isEmpty -> EmptyState(
                    message = stringResource(
                        when (state.tab) {
                            ShortsRepository.TAB_FOLLOWING -> R.string.tok_empty_following
                            ShortsRepository.TAB_FRIENDS -> R.string.tok_empty_friends
                            else -> R.string.tok_empty
                        }
                    ),
                    modifier = Modifier.fillMaxSize(),
                )

                else -> VerticalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = !pagerLocked,
                    key = { index -> state.items.getOrNull(index)?.id ?: index },
                ) { page ->
                    val short = state.items.getOrNull(page) ?: return@VerticalPager

                    ShortPage(
                        short = short,
                        active = page == pagerState.currentPage,
                        player = engine.exo,
                        clean = short.id in cleanIds,
                        onLike = { viewModel.toggleLike(short) },
                        onFollow = { viewModel.toggleFollow(short) },
                        onSave = { viewModel.toggleSave(short) },
                        onComments = { commentsFor = short },
                        onTag = onOpenTag,
                        onSound = onOpenSound,
                        onCreator = onOpenCreator,
                        onMenu = { menuFor = short },
                        onExitClean = { cleanIds = cleanIds - short.id },
                        onFastHold = { holding ->
                            pagerLocked = holding
                            engine.setSpeed(if (holding) FAST_HOLD_SPEED else currentPlayback.speed)
                        },
                        onScrubbing = { pagerLocked = it },
                    )
                }
            }

            playbackError?.let { reason ->
                Column(
                    Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 32.dp)
                        .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        TokIcons.Alert,
                        contentDescription = null,
                        tint = StatusError,
                        modifier = Modifier.size(30.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(reason, color = Color.White, fontSize = 14.sp)
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = engine::retry) {
                        Text(stringResource(R.string.retry), color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            if (!currentClean) {
                TopBar(
                    tab = state.tab,
                    showTabs = fixedTab == null && !state.fixed,
                    showTitle = !state.fixed,
                    onTab = viewModel::setTab,
                    onExplore = onExplore,
                    onBack = onBack,
                    onSearch = onSearch,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = padding.calculateTopPadding()),
                )
            }
        }
    }

    commentsFor?.let { short ->
        TokCommentsSheet(
            short = short,
            onDismiss = { commentsFor = null },
            onCounted = { viewModel.setCommentCount(short.id, it) },
            onCreator = { id -> commentsFor = null; onOpenCreator(id) },
        )
    }

    menuFor?.let { short ->
        TokLongPressSheet(
            short = short,
            prefs = playback,
            onDismiss = { menuFor = null },
            onFavorite = { viewModel.toggleSave(short) },
            onSpeed = viewModel::setSpeed,
            onClean = { cleanIds = cleanIds + short.id },
            onAutoScroll = viewModel::setAutoScroll,
            onDataSaver = viewModel::setDataSaver,
            extraActions = buildList {
                if (short.allowDownload || short.isMine) {
                    add(
                        TokMenuAction(
                            icon = TokIcons.Download,
                            label = stringResource(R.string.tok_menu_save_video),
                            onClick = { viewModel.saveToDevice(short) },
                        )
                    )
                }
                if (!short.isMine && short.privacy == ShortsRepository.PRIVACY_EVERYONE) {
                    add(
                        TokMenuAction(
                            icon = TokIcons.Repost,
                            label = stringResource(if (short.reposted) R.string.tok_menu_unrepost else R.string.tok_menu_repost),
                            tint = if (short.reposted) TokColors.Saved else Color.White,
                            onClick = { viewModel.toggleRepost(short) },
                        )
                    )
                }
                if (onStitch != null && (short.allowStitch || short.isMine)) {
                    add(
                        TokMenuAction(
                            icon = TokIcons.Clapper,
                            label = stringResource(R.string.tok_menu_stitch),
                            onClick = { menuFor = null; onStitch(short.id) },
                        )
                    )
                }
                add(
                    TokMenuAction(
                        icon = TokIcons.Videos,
                        label = stringResource(R.string.tok_menu_add_collection),
                        onClick = { menuFor = null; collectionFor = short },
                    )
                )
                if (short.slug.isNotBlank()) {
                    val copied = stringResource(R.string.tok_link_copied)
                    add(
                        TokMenuAction(
                            icon = TokIcons.Link,
                            label = stringResource(R.string.tok_menu_copy_link),
                            onClick = {
                                clipboard.setText(
                                    androidx.compose.ui.text.AnnotatedString(
                                        shortLink(com.animeh.app.BuildConfig.LINK_HOST, short.slug)
                                    )
                                )
                                scope.launch { snackbar.showSnackbar(copied) }
                            },
                        )
                    )
                }
            },
            extraRows = if (short.isMine) {
                listOf(
                    TokMenuRow(
                        label = stringResource(R.string.tok_delete),
                        danger = true,
                        onClick = { confirmDelete = short },
                    )
                )
            } else listOf(
                TokMenuRow(
                    label = stringResource(R.string.tok_menu_not_interested),
                    onClick = { viewModel.notInterested(short) },
                ),
                TokMenuRow(
                    label = stringResource(R.string.tok_menu_report),
                    danger = true,
                    onClick = { reportFor = short },
                ),
            ),
        )
    }

    reportFor?.let { short ->
        TokReportSheet(
            onDismiss = { reportFor = null },
            onReason = { reason -> viewModel.report(short, reason) },
        )
    }

    collectionFor?.let { short ->
        TokSaveToCollectionSheet(shortId = short.id, onDismiss = { collectionFor = null })
    }

    confirmDelete?.let { short ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.tok_delete)) },
            text = { Text(stringResource(R.string.tok_delete_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = null
                        viewModel.delete(short)
                    }
                ) { Text(stringResource(R.string.delete), color = StatusError) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/** The speed a held screen edge plays at. */
private const val FAST_HOLD_SPEED = 2f

/**
 * The way back, the three feeds, and search — drawn over the video rather
 * than in a bar of its own, because the video is the screen.
 */
@Composable
private fun TopBar(
    tab: String,
    showTabs: Boolean,
    showTitle: Boolean,
    onTab: (String) -> Unit,
    onExplore: () -> Unit,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            TokShadowIcon(TokIcons.Back, stringResource(R.string.tok_back_to_app), tint = Color.White, size = 24.dp)
        }

        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showTabs) {
                FeedTab(
                    label = stringResource(R.string.tok_explore),
                    selected = false,
                    onClick = onExplore,
                )
                Spacer(Modifier.width(16.dp))
                FeedTab(
                    label = stringResource(R.string.tok_following),
                    selected = tab == ShortsRepository.TAB_FOLLOWING,
                    onClick = { onTab(ShortsRepository.TAB_FOLLOWING) },
                )
                Spacer(Modifier.width(16.dp))
                FeedTab(
                    label = stringResource(R.string.tok_for_you),
                    selected = tab == ShortsRepository.TAB_FOR_YOU,
                    onClick = { onTab(ShortsRepository.TAB_FOR_YOU) },
                )
            } else if (showTitle) {
                FeedTab(label = stringResource(R.string.tok_tab_friends), selected = true, onClick = {})
            }
        }

        IconButton(onClick = onSearch) {
            TokShadowIcon(TokIcons.Search, stringResource(R.string.search), tint = Color.White, size = 24.dp)
        }
    }
}

@Composable
private fun FeedTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            label,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.6f),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            fontSize = 16.sp,
            style = LocalTextStyle.current.copy(shadow = TextShadow),
            modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 2.dp, vertical = 6.dp),
        )

        // The underline, not a chip: a chip on top of a video reads as part of
        // the video.
        Box(
            Modifier
                .width(28.dp)
                .height(3.dp)
                .background(if (selected) Color.White else Color.Transparent, RoundedCornerShape(2.dp))
        )
    }
}

/**
 * One video, full screen, with everything drawn over it.
 */
@Composable
private fun ShortPage(
    short: ShortDto,
    active: Boolean,
    player: ExoPlayer,
    clean: Boolean,
    onLike: () -> Unit,
    onFollow: () -> Unit,
    onSave: () -> Unit,
    onComments: () -> Unit,
    onTag: (String) -> Unit,
    onSound: (Long) -> Unit,
    onCreator: (Long) -> Unit,
    onMenu: () -> Unit,
    onExitClean: () -> Unit,
    onFastHold: (Boolean) -> Unit,
    onScrubbing: (Boolean) -> Unit,
) {
    var paused by remember(short.id) { mutableStateOf(false) }
    var fast by remember(short.id) { mutableStateOf(false) }

    // A page that scrolls away forgets it was paused.
    LaunchedEffect(active) {
        if (!active) paused = false
    }

    // Where each double tap landed, for the hearts that rise from it.
    val bursts = remember(short.id) { mutableStateListOf<HeartBurst>() }
    val currentShort by rememberUpdatedState(short)
    val currentOnFastHold by rememberUpdatedState(onFastHold)

    // Decides what a press becomes: menu, edge 2x, tap or swipe to profile.
    val arbiter = remember(short.id) { TokGestureArbiter() }
    val swipe = remember(short.id) { TokGestureArbiter() }
    // How far the page follows a left swipe before it lets go into the profile.
    val dragX = remember(short.id) { Animatable(0f) }
    val scope = rememberCoroutineScope()

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .graphicsLayer { translationX = dragX.value }
    ) {
        val resize = remember(short.id, short.fitMode, short.width, short.height, maxWidth, maxHeight) {
            resizeFor(short, maxWidth.value, maxHeight.value)
        }

        val fills = resize == AspectRatioFrameLayout.RESIZE_MODE_ZOOM

        // The cover, under the surface, laid in the way the video will be.
        if (short.coverUrl.isNotBlank()) {
            AsyncImage(
                model = short.coverUrl,
                contentDescription = null,
                contentScale = if (fills) ContentScale.Crop else ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (active) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                        setKeepContentOnPlayerReset(true)
                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    }
                },
                update = { view ->
                    view.player = player
                    view.resizeMode = resize
                },
                onRelease = { view -> view.player = null },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Tap pauses, double tap likes, a long press in the middle opens the
        // menu, a long press at either edge plays at 2x until let go, and a
        // left swipe slides into the creator's profile.
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(short.id) {
                    detectTapGestures(
                        onPress = { at ->
                            arbiter.onDown(at.x, size.width.toFloat(), overScrubBar = false)
                            tryAwaitRelease()
                            if (arbiter.restoreSpeedOnUp) {
                                fast = false
                                currentOnFastHold(false)
                            }
                            arbiter.onUp()
                        },
                        onLongPress = {
                            when (arbiter.onLongPress()) {
                                TokGesture.EdgeHoldFast -> {
                                    fast = true
                                    currentOnFastHold(true)
                                }
                                TokGesture.LongPressMenu -> onMenu()
                                else -> Unit
                            }
                        },
                        onTap = {
                            paused = !paused
                            player.playWhenReady = !paused
                        },
                        onDoubleTap = { at ->
                            bursts += HeartBurst(System.nanoTime(), at)
                            if (!currentShort.liked) onLike()
                        },
                    )
                }
                .pointerInput(short.id) {
                    detectHorizontalDragGestures(
                        onDragStart = { at -> swipe.onDown(at.x, size.width.toFloat(), overScrubBar = false) },
                        onHorizontalDrag = { change, dx ->
                            swipe.onHorizontalDrag(dx, size.width.toFloat())
                            change.consume()
                            scope.launch { dragX.snapTo((dragX.value + dx).coerceIn(-size.width * 0.5f, 0f)) }
                        },
                        onDragEnd = {
                            val ended = swipe.onUp()
                            scope.launch {
                                if (ended == TokGesture.SwipeToProfile) {
                                    dragX.animateTo(-size.width.toFloat() * 0.6f, tween(120))
                                    onCreator(currentShort.creator.id)
                                    dragX.snapTo(0f)
                                } else {
                                    dragX.animateTo(0f, spring())
                                }
                            }
                        },
                        onDragCancel = {
                            swipe.onUp()
                            scope.launch { dragX.animateTo(0f, spring()) }
                        },
                    )
                }
        )

        bursts.forEach { burst ->
            key(burst.id) {
                HeartPop(burst = burst, onDone = { bursts.remove(burst) })
            }
        }

        AnimatedVisibility(
            visible = paused,
            enter = fadeIn() + scaleIn(initialScale = 1.4f),
            exit = fadeOut() + scaleOut(targetScale = 0.8f),
            modifier = Modifier.align(Alignment.Center),
        ) {
            TokShadowIcon(
                TokIcons.Play,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.85f),
                size = 76.dp,
            )
        }

        if (fast) {
            Text(
                stringResource(R.string.tok_fast_hint),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 96.dp)
                    .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }

        if (clean) {
            TextButton(
                onClick = onExitClean,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp),
            ) {
                Text(stringResource(R.string.tok_clean_exit), color = Color.White.copy(alpha = 0.8f))
            }
        } else {
            // A wash under the text, so a caption over a bright video stays
            // readable without a box around it.
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(280.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))
                        )
                    )
            )

            Caption(
                short = short,
                playing = active && !paused,
                onTag = onTag,
                onSound = onSound,
                onCreator = onCreator,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(TokDims.CaptionWidthFraction)
                    .padding(start = 12.dp, bottom = 18.dp),
            )

            ActionRail(
                short = short,
                spinning = active && !paused,
                onLike = onLike,
                onSave = onSave,
                onComments = onComments,
                onFollow = onFollow,
                onCreator = onCreator,
                onSound = onSound,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 18.dp),
            )
        }

        if (active) {
            ProgressBar(
                player = player,
                alwaysShown = shouldShowProgress(short.durationMs, touched = false),
                onScrubbing = onScrubbing,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            )
        }
    }
}

/**
 * How a video should be laid into the frame it plays in.
 *
 * Filling the screen is right when a video very nearly fits: a 9:16 clip on a
 * 20:9 phone loses about a fifth of its width to the sides, and putting bars
 * around something that was shot to be watched full-bleed would be the wrong
 * answer. It is wrong when the two shapes disagree — a landscape video cropped
 * to a vertical screen loses most of its picture, which is the complaint this
 * exists to answer.
 *
 * So the question asked is how much would be lost rather than which way up the
 * video is, and [ShortsRepository.FIT_FILL] is the uploader saying to fill it
 * regardless. Nothing here changes the file: every pixel is still in the
 * bucket, and this only decides which of them reach the screen.
 *
 * Unknown dimensions fall to fitting. A video whose size the server never
 * recorded is more likely to be something unusual than something 9:16, and
 * fitting is the choice that cannot cut anything off.
 */
private fun resizeFor(short: ShortDto, frameWidth: Float, frameHeight: Float): Int {
    if (short.fitMode == ShortsRepository.FIT_FILL) {
        return AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    }

    if (short.width <= 0 || short.height <= 0 || frameWidth <= 0f || frameHeight <= 0f) {
        return AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    val video = short.height.toFloat() / short.width
    val frame = frameHeight / frameWidth

    // What covering the frame would cut off, as a share of the video. The
    // shorter of the two ratios against the longer, whichever way round they
    // are: the overflow is in width when the video is the flatter of the two
    // and in height when it is the taller.
    val lost = 1f - minOf(video, frame) / maxOf(video, frame)

    return if (lost <= MAX_CROP) {
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    } else {
        AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
}

/**
 * How much of a video may be cut off to make it fill the screen.
 *
 * A quarter. Under it the crop reads as the video simply fitting the phone;
 * over it — a square clip on a tall screen, and every landscape one — what goes
 * missing is the picture.
 */
private const val MAX_CROP = 0.25f

/** How many of the next covers are fetched ahead of the swipe. */
private const val COVER_PREFETCH = 4

/**
 * Who made it, when, what they said, and what it is playing.
 *
 * The description is cut to two lines with "daha fazla"; hashtags stay inline
 * and tappable, the way the tag page will find them.
 */
@Composable
private fun Caption(
    short: ShortDto,
    playing: Boolean,
    onTag: (String) -> Unit,
    onSound: (Long) -> Unit,
    onCreator: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember(short.id) { mutableStateOf(false) }
    val ago = remember(short.createdAt) { tokAgo(short.createdAt, System.currentTimeMillis()) }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "@${short.creator.username.ifBlank { short.creator.displayName }}",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                maxLines = 1,
                style = LocalTextStyle.current.copy(shadow = TextShadow),
                modifier = Modifier.weight(1f, fill = false).clickable { onCreator(short.creator.id) },
            )
            if (ago != null) {
                Text(
                    " · $ago",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 14.sp,
                    style = LocalTextStyle.current.copy(shadow = TextShadow),
                )
            }
        }

        if (short.description.isNotBlank()) {
            val cut = remember(short.description) { collapseCaption(short.description) }
            val shown = if (expanded || !cut.truncated) short.description else cut.head
            val more = stringResource(if (expanded) R.string.tok_caption_less else R.string.tok_caption_more)
            val text = remember(shown, short.tags, cut.truncated, expanded, more) {
                buildAnnotatedString {
                    appendTagged(shown, short.tags, onTag)
                    if (cut.truncated) {
                        append(if (expanded) "  " else "… ")
                        withLink(
                            LinkAnnotation.Clickable("more") { expanded = !expanded }
                        ) {
                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.85f))) {
                                append(more)
                            }
                        }
                    }
                }
            }
            Text(
                text,
                color = Color.White,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                style = LocalTextStyle.current.copy(shadow = TextShadow),
            )
        }

        // A stitch says whose video it began with; tapping goes to them.
        short.stitchSource?.let { source ->
            Text(
                stringResource(
                    R.string.tok_stitch_chip,
                    source.creator.username.ifBlank { source.creator.displayName },
                ),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
                    .clickable { onCreator(source.creator.id) }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }

        short.sound?.let { sound ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { onSound(sound.id) },
            ) {
                Icon(
                    TokIcons.Music,
                    contentDescription = stringResource(R.string.tok_sound),
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(6.dp))
                // Scrolls while the video plays, as a long sound name would
                // otherwise be cut to its first few words.
                Text(
                    "${sound.title} · ${sound.author}",
                    color = Color.White,
                    fontSize = 13.sp,
                    maxLines = 1,
                    style = LocalTextStyle.current.copy(shadow = TextShadow),
                    modifier = Modifier
                        .widthIn(max = 200.dp)
                        .then(if (playing) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier),
                )
            }
        }
    }
}

/**
 * Appends [text] with every `#tag` the server parsed made bold and tappable.
 * The tag list comes from the server, so what is tappable is exactly what the
 * tag page will find.
 */
private fun androidx.compose.ui.text.AnnotatedString.Builder.appendTagged(
    text: String,
    tags: List<String>,
    onTag: (String) -> Unit,
) {
    if (tags.isEmpty()) {
        append(text)
        return
    }
    val wanted = tags.associateBy { it.lowercase() }
    val pattern = Regex("#([\\p{L}\\p{N}_]+)")
    var last = 0
    pattern.findAll(text).forEach { match ->
        val tag = wanted[match.groupValues[1].lowercase()] ?: return@forEach
        append(text.substring(last, match.range.first))
        withLink(LinkAnnotation.Clickable("tag:$tag") { onTag(tag) }) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(match.value) }
        }
        last = match.range.last + 1
    }
    append(text.substring(last))
}

/**
 * The column of buttons down the right.
 */
@Composable
private fun ActionRail(
    short: ShortDto,
    spinning: Boolean,
    onLike: () -> Unit,
    onSave: () -> Unit,
    onComments: () -> Unit,
    onFollow: () -> Unit,
    onCreator: (Long) -> Unit,
    onSound: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Avatar and follow, like, comment, favourite, then the sound disc. There
    // is no share button: links are copied from the long-press menu.
    Column(
        modifier = modifier.width(60.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(TokDims.Rail),
    ) {
        Box(contentAlignment = Alignment.BottomCenter, modifier = Modifier.padding(bottom = 8.dp)) {
            AsyncImage(
                model = short.creator.avatar,
                contentDescription = short.creator.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(TextMuted)
                    .border(1.5.dp, Color.White, CircleShape)
                    .clickable { onCreator(short.creator.id) },
            )

            // The plus under the avatar, exactly where the thumb already is.
            // Hidden on your own video and once you already follow.
            if (!short.isMine && !short.following) {
                Box(
                    Modifier
                        .offset(y = 10.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(TokColors.Red)
                        .clickable(onClick = onFollow),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        TokIcons.Plus,
                        contentDescription = stringResource(R.string.tok_follow),
                        tint = Color.White,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }

        LikeAction(
            liked = short.liked,
            label = tokCount(short.likeCount),
            description = stringResource(R.string.tok_like),
            onClick = onLike,
        )

        RailAction(
            icon = TokIcons.Comment,
            tint = Color.White,
            label = tokCount(short.commentCount),
            description = stringResource(R.string.tok_comment),
            onClick = onComments,
        )

        RailAction(
            icon = TokIcons.Bookmark,
            tint = if (short.saved) SavedYellow else Color.White,
            label = tokCount(short.saveCount),
            description = stringResource(R.string.tok_save),
            onClick = onSave,
        )

        short.sound?.let { sound ->
            SoundDisc(
                cover = sound.coverUrl.ifBlank { short.coverUrl },
                spinning = spinning,
                description = stringResource(R.string.tok_sound),
                onClick = { onSound(sound.id) },
            )
        }
    }
}

/** The yellow of a saved video, as the rail shows it. */
private val SavedYellow = TokColors.Saved

/** The red of a liked video. */
private val LikedRed = TokColors.Red

@Composable
private fun RailAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    label: String,
    description: String,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            TokShadowIcon(icon, description, tint = tint, size = 34.dp)
        }

        if (label.isNotBlank()) {
            Text(
                label,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                style = LocalTextStyle.current.copy(shadow = TextShadow),
            )
        }
    }
}

/**
 * The like button, with the little jump a like makes.
 */
@Composable
private fun LikeAction(liked: Boolean, label: String, description: String, onClick: () -> Unit) {
    val scale = remember { Animatable(1f) }
    var seen by remember { mutableStateOf(liked) }

    LaunchedEffect(liked) {
        // Only on a change, not when the page first draws an old like.
        if (liked && !seen) {
            scale.snapTo(0.7f)
            scale.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 500f))
        }
        seen = liked
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            TokShadowIcon(
                TokIcons.Heart,
                description,
                tint = if (liked) LikedRed else Color.White,
                size = 34.dp,
                modifier = Modifier.graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                },
            )
        }

        if (label.isNotBlank()) {
            Text(
                label,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                style = LocalTextStyle.current.copy(shadow = TextShadow),
            )
        }
    }
}

/**
 * The record that turns while the video plays — the sound's cover in a black
 * disc, the way the sound page is reached.
 */
@Composable
private fun SoundDisc(cover: String, spinning: Boolean, description: String, onClick: () -> Unit) {
    val angle = remember { Animatable(0f) }

    LaunchedEffect(spinning) {
        // Picks up from where it stopped rather than snapping back to zero.
        while (spinning) {
            angle.animateTo(angle.value + 360f, tween(DISC_TURN_MS, easing = LinearEasing))
            angle.snapTo(angle.value % 360f)
        }
    }

    Box(
        Modifier
            .size(46.dp)
            .graphicsLayer { rotationZ = angle.value }
            .clip(CircleShape)
            .background(
                Brush.radialGradient(listOf(Color(0xFF3A3A3A), Color(0xFF111111)))
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (cover.isNotBlank()) {
            AsyncImage(
                model = cover,
                contentDescription = description,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(28.dp).clip(CircleShape).background(TextMuted),
            )
        } else {
            Icon(TokIcons.Music, description, tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

/** One full turn of the sound disc. */
private const val DISC_TURN_MS = 5_000

/** The shadow under text drawn straight onto video. */
private val TextShadow = Shadow(color = Color.Black.copy(alpha = 0.45f), offset = Offset(0f, 1.5f), blurRadius = 3f)

/** One double tap's heart. */
private data class HeartBurst(val id: Long, val at: Offset)

/**
 * A heart that pops where the double tap landed, tilts, rises and fades.
 */
@Composable
private fun HeartPop(burst: HeartBurst, onDone: () -> Unit) {
    val progress = remember { Animatable(0f) }
    // A small random tilt, so a run of double taps does not stamp the same
    // heart in the same place.
    val tilt = remember { (-18..18).random().toFloat() }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val half = with(density) { 48.dp.toPx() }

    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(HEART_MS, easing = FastOutSlowInEasing))
        onDone()
    }

    val t = progress.value
    val scale = when {
        t < 0.15f -> 0.6f + t / 0.15f * 0.7f
        t < 0.3f -> 1.3f - (t - 0.15f) / 0.15f * 0.3f
        else -> 1f + (t - 0.3f) * 0.4f
    }
    val alpha = if (t < 0.6f) 1f else 1f - (t - 0.6f) / 0.4f

    TokShadowIcon(
        TokIcons.Heart,
        contentDescription = null,
        tint = LikedRed,
        size = 96.dp,
        modifier = Modifier.graphicsLayer {
            translationX = burst.at.x - half
            translationY = burst.at.y - half - t * half * 1.2f
            rotationZ = tilt
            scaleX = scale
            scaleY = scale
            this.alpha = alpha.coerceIn(0f, 1f)
        },
    )
}

/** How long a double-tap heart lasts. */
private const val HEART_MS = 900

/**
 * The thin bar along the bottom: how far through the video is.
 *
 * Two pixels while watching, so it never competes with the picture. Pressed
 * or dragged, it grows, shows a handle and the time, and lets go into a seek
 * — so a long video can be scrubbed without a control bar.
 */
@Composable
private fun ProgressBar(
    player: ExoPlayer,
    alwaysShown: Boolean,
    onScrubbing: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var fraction by remember { mutableFloatStateOf(0f) }
    var buffered by remember { mutableFloatStateOf(0f) }
    var duration by remember { mutableLongStateOf(0L) }
    var scrub by remember { mutableStateOf<Float?>(null) }

    // Read off the player a few times a second. The player has no position
    // callback, and this is the one screen where the bar has to move smoothly.
    LaunchedEffect(player) {
        while (true) {
            val length = player.duration
            if (length > 0) {
                duration = length
                if (scrub == null) fraction = (player.currentPosition.toFloat() / length).coerceIn(0f, 1f)
                buffered = (player.bufferedPosition.toFloat() / length).coerceIn(0f, 1f)
            } else {
                fraction = 0f
                buffered = 0f
            }
            withFrameMillis { }
            delay(PROGRESS_TICK_MS)
        }
    }

    val active = scrub != null
    val currentOnScrubbing by rememberUpdatedState(onScrubbing)
    LaunchedEffect(active) { currentOnScrubbing(active) }
    // Short videos show the bar only while it is being dragged; from fifteen
    // seconds up it is always there.
    val visible = alwaysShown || active
    val height by animateDpAsState(if (active) 6.dp else 2.dp, label = "bar")
    val shown = scrub ?: fraction

    Box(modifier) {
        if (active && duration > 0) {
            Text(
                "${clock((shown * duration).toLong())} / ${clock(duration)}",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                style = LocalTextStyle.current.copy(shadow = TextShadow),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp),
            )
        }

        BoxWithConstraints(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                // The target is taller than the bar: two pixels cannot be hit.
                .height(28.dp)
                .pointerInput(player) {
                    detectHorizontalDragGestures(
                        onDragStart = { at -> scrub = (at.x / size.width).coerceIn(0f, 1f) },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            scrub = (change.position.x / size.width).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            scrub?.let { target ->
                                if (duration > 0) player.seekTo((target * duration).toLong())
                                fraction = target
                            }
                            scrub = null
                        },
                        onDragCancel = { scrub = null },
                    )
                }
                .pointerInput(player) {
                    detectTapGestures { at ->
                        val target = (at.x / size.width).coerceIn(0f, 1f)
                        if (duration > 0) player.seekTo((target * duration).toLong())
                        fraction = target
                    }
                },
            contentAlignment = Alignment.BottomStart,
        ) {
            val width = maxWidth

            if (visible) Box(
                Modifier
                    .fillMaxWidth()
                    .height(height)
                    .background(Color.White.copy(alpha = 0.22f))
            )
            if (visible) Box(
                Modifier
                    .width(width * buffered)
                    .height(height)
                    .background(Color.White.copy(alpha = 0.28f))
            )
            if (visible) Box(
                Modifier
                    .width(width * shown)
                    .height(height)
                    .background(Color.White.copy(alpha = if (active) 1f else 0.85f))
            )

            if (active) {
                Box(
                    Modifier
                        .offset(x = (width * shown) - 7.dp, y = 4.dp)
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                )
            }
        }
    }
}

/** How often the bar reads the player's position. */
private const val PROGRESS_TICK_MS = 40L

/** Milliseconds as m:ss. */
private fun clock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

/**
 * A count as a viewer reads it.
 *
 * 12.4B rather than 12400: the exact number is not what anybody is looking at,
 * and five digits under an icon do not fit.
 */
internal fun tokCount(value: Long): String = when {
    value <= 0 -> ""
    value < 1_000 -> value.toString()
    value < 1_000_000 -> {
        val thousands = value / 100 / 10.0
        if (thousands >= 100) "${value / 1_000}B" else "${trim(thousands)}B"
    }
    else -> {
        val millions = value / 100_000 / 10.0
        "${trim(millions)}M"
    }
}

private fun trim(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString() else String.format("%.1f", value)
