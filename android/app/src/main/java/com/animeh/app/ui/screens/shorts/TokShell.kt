package com.animeh.app.ui.screens.shorts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.animeh.app.R
import com.animeh.app.data.repository.ShortsRepository
import com.animeh.app.ui.navigation.Routes
import com.animeh.app.ui.screens.shorts.theme.TokColors
import com.animeh.app.ui.screens.shorts.theme.TokDims
import com.animeh.app.ui.screens.shorts.theme.TokTab
import com.animeh.app.ui.screens.shorts.wellbeing.TokScreenTimeGate
import com.animeh.app.ui.screens.shorts.inbox.TokInboxScreen
import com.animeh.app.ui.screens.shorts.profile.TokProfileScreen

/**
 * Tok mode: the feed with its own bottom bar — Home · Friends · + · Inbox ·
 * Profile. The bar is black over the feeds and the sheet colour elsewhere.
 * The middle button opens the studio instead of switching tabs.
 */
@Composable
fun TokShell(
    start: TokTab,
    onExit: () -> Unit,
    navController: NavHostController,
    myId: Long,
) {
    var tab by rememberSaveable { mutableStateOf(if (start.isAction) TokTab.Home else start) }
    var homeReselect by remember { mutableIntStateOf(0) }
    val bell: ShortNotificationsViewModel = hiltViewModel()
    val unread = bell.state.collectAsStateWithLifecycle().value.unread

    val openTag: (String) -> Unit = { navController.navigate(Routes.shortsTag(it)) }
    val openSound: (Long) -> Unit = { navController.navigate(Routes.shortsSound(it)) }
    val openCreator: (Long) -> Unit = { navController.navigate(Routes.shortsCreator(it)) }
    val openSearch: () -> Unit = { navController.navigate(Routes.SHORTS_SEARCH) }
    val openExplore: () -> Unit = { navController.navigate(Routes.SHORTS_EXPLORE) }
    val openStitch: (Long) -> Unit = { navController.navigate(Routes.tokStitch(it)) }

    // Back from any tab but Home goes to Home first, as it does in the bar.
    BackHandler(enabled = tab != TokTab.Home) { tab = TokTab.Home }

    val onVideo = tab == TokTab.Home || tab == TokTab.Friends

    Column(Modifier.fillMaxSize().background(if (onVideo) Color.Black else TokColors.Sheet)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            TokScreenTimeGate(active = onVideo) {
                when (tab) {
                    TokTab.Home, TokTab.Create -> ShortsScreen(
                        onBack = onExit,
                        onOpenTag = openTag,
                        onOpenSound = openSound,
                        onOpenCreator = openCreator,
                        onSearch = openSearch,
                        onExplore = openExplore,
                        homeReselect = homeReselect,
                        onStitch = openStitch,
                    )

                    TokTab.Friends -> ShortsScreen(
                        onBack = onExit,
                        onOpenTag = openTag,
                        onOpenSound = openSound,
                        onOpenCreator = openCreator,
                        onSearch = openSearch,
                        fixedTab = ShortsRepository.TAB_FRIENDS,
                        onStitch = openStitch,
                        viewModel = hiltViewModel(key = "tok-friends"),
                    )

                    TokTab.Inbox -> TokInboxScreen(
                        onOpenCreator = openCreator,
                        onOpenShort = { navController.navigate(Routes.shortsById(it)) },
                    )

                    TokTab.Profile -> if (myId != 0L) {
                        TokProfileScreen(
                            userId = myId,
                            isSelfTab = true,
                            onBack = { tab = TokTab.Home },
                            onOpenList = { navController.navigate(Routes.SHORTS_LIST_OPEN) },
                            onEditProfile = { navController.navigate(Routes.SHORTS_PROFILE) },
                            onOpenCollection = { navController.navigate(Routes.tokCollection(it)) },
                            onOpenPlaylist = { navController.navigate(Routes.tokPlaylist(it)) },
                            onOpenSettings = { navController.navigate(Routes.TOK_SETTINGS) },
                            onOpenDrafts = { navController.navigate(Routes.TOK_DRAFTS) },
                            viewModel = hiltViewModel(key = "tok-me"),
                        )
                    } else {
                        SignInPrompt(onSignIn = { navController.navigate(Routes.LOGIN) })
                    }
                }
            }
        }

        TokBottomBar(
            selected = tab,
            onVideo = onVideo,
            unread = unread,
            onSelect = { picked ->
                when {
                    picked.isAction -> navController.navigate(Routes.TOK_CAMERA)
                    picked == tab && picked == TokTab.Home -> homeReselect++
                    else -> tab = picked
                }
            },
        )
    }
}

@Composable
private fun SignInPrompt(onSignIn: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(TokIcons.Profile, null, tint = TokColors.Muted, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.tok_profile_sign_in), color = Color.White, fontSize = 15.sp)
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onSignIn,
            colors = ButtonDefaults.buttonColors(containerColor = TokColors.Red, contentColor = Color.White),
            shape = RoundedCornerShape(4.dp),
        ) { Text(stringResource(R.string.tok_sign_in_action)) }
    }
}

@Composable
private fun TokBottomBar(
    selected: TokTab,
    onVideo: Boolean,
    unread: Int,
    onSelect: (TokTab) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (onVideo) Color.Black else TokColors.Sheet)
            .navigationBarsPadding()
            .height(TokDims.BottomBar),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TokTab.entries.forEach { tab ->
            Box(
                Modifier
                    .weight(1f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onSelect(tab) },
                contentAlignment = Alignment.Center,
            ) {
                if (tab.isAction) {
                    TokCreateButton(onClick = { onSelect(tab) })
                } else {
                    BarItem(
                        icon = iconFor(tab, tab == selected),
                        label = stringResource(labelFor(tab)),
                        selected = tab == selected,
                        badge = if (tab == TokTab.Inbox) unread else 0,
                    )
                }
            }
        }
    }
}

private fun iconFor(tab: TokTab, selected: Boolean): ImageVector = when (tab) {
    TokTab.Home -> if (selected) TokIcons.HomeFilled else TokIcons.Home
    TokTab.Friends -> TokIcons.Friends
    TokTab.Create -> TokIcons.Plus
    TokTab.Inbox -> TokIcons.Inbox
    TokTab.Profile -> TokIcons.Profile
}

private fun labelFor(tab: TokTab): Int = when (tab) {
    TokTab.Home -> R.string.tok_tab_home
    TokTab.Friends -> R.string.tok_tab_friends
    TokTab.Create -> R.string.tok_tab_create
    TokTab.Inbox -> R.string.tok_tab_inbox
    TokTab.Profile -> R.string.tok_tab_profile
}

@Composable
private fun BarItem(icon: ImageVector, label: String, selected: Boolean, badge: Int) {
    val tint = if (selected) Color.White else Color.White.copy(alpha = 0.6f)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.TopEnd) {
            Icon(icon, label, tint = tint, modifier = Modifier.size(TokDims.BottomIcon))
            if (badge > 0) {
                Text(
                    if (badge > 99) "99+" else badge.toString(),
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .offset(x = 8.dp, y = (-4).dp)
                        .background(TokColors.Red, CircleShape)
                        .padding(horizontal = 4.dp, vertical = 0.dp),
                )
            }
        }
        Text(
            label,
            color = tint,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/**
 * The middle "+": a white key with a cyan edge peeking out on the left and a
 * red one on the right.
 */
@Composable
fun TokCreateButton(onClick: () -> Unit) {
    Box(
        Modifier.size(width = 48.dp, height = 30.dp).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .offset(x = (-4).dp)
                .size(width = 40.dp, height = 30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(TokColors.Cyan)
        )
        Box(
            Modifier
                .offset(x = 4.dp)
                .size(width = 40.dp, height = 30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(TokColors.Red)
        )
        Box(
            Modifier
                .size(width = 40.dp, height = 30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White),
            contentAlignment = Alignment.Center,
        ) {
            Icon(TokIcons.Plus, stringResource(R.string.tok_tab_create), tint = Color.Black, modifier = Modifier.size(20.dp))
        }
    }
}
