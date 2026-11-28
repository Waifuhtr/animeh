package com.animeh.app.ui.screens.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.animeh.app.R
import com.animeh.app.data.prefs.AuthState
import com.animeh.app.data.prefs.user
import com.animeh.app.ui.screens.shorts.ShortsProfileCard
import com.animeh.app.ui.components.AvatarWithFrame
import com.animeh.app.ui.components.EmptyState
import com.animeh.app.ui.components.formatWatched
import com.animeh.app.ui.theme.SurfaceCard
import com.animeh.app.ui.theme.profileTheme
import com.animeh.app.ui.theme.TextMuted
import com.animeh.app.ui.theme.TextSecondary

@Composable
fun ProfileScreen(
    authState: AuthState,
    onSignIn: () -> Unit,
    onSettings: () -> Unit,
    onChangePassword: () -> Unit,
    onFriends: () -> Unit = {},
    onPublicProfile: (Long) -> Unit = {},
    onFrameShop: () -> Unit = {},
    onLeaderboard: () -> Unit = {},
    /** This month or this year, in numbers. */
    onRecap: () -> Unit = {},
    onShorts: () -> Unit = {},
    onEditTokProfile: () -> Unit = {},
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    // Watched minutes and ranks move with every episode.
    com.animeh.app.ui.components.OnResumed(viewModel::refresh)

    val user = authState.user

    if (user == null) {
        EmptyState(
            message = stringResource(R.string.auth_login_required),
            icon = Icons.Filled.Person,
            actionLabel = stringResource(R.string.auth_login),
            onAction = onSignIn,
            modifier = Modifier.fillMaxSize(),
        )
        return
    }

    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val uploading by viewModel.uploadingAvatar.collectAsStateWithLifecycle()
    val pendingAvatar by viewModel.pendingAvatar.collectAsStateWithLifecycle()
    val wallet by viewModel.wallet.collectAsStateWithLifecycle()
    val themeSlug by viewModel.theme.collectAsStateWithLifecycle()
    val frame by viewModel.frame.collectAsStateWithLifecycle()
    val avatarVersion by viewModel.avatarVersion.collectAsStateWithLifecycle()

    // A file and a version together, so a replaced picture is not served
    // from the memory cache under the old one's name.
    val context = androidx.compose.ui.platform.LocalContext.current
    val savedAvatar = remember(user.id, avatarVersion) {
        viewModel.savedAvatar(user.id)?.let { file ->
            coil.request.ImageRequest.Builder(context)
                .data(file)
                .memoryCacheKey("avatar-${user.id}-$avatarVersion")
                .diskCachePolicy(coil.request.CachePolicy.DISABLED)
                .build()
        }
    }

    val theme = profileTheme(themeSlug)

    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> uri?.let(viewModel::uploadAvatar) }

    // Every time the tab comes forward, not only the first. Coming back from
    // the shop with a frame just bought and points just spent is the case
    // that matters: without this the header would show the old frame and the
    // old balance until the app was restarted.
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState()),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                // The colour they chose, behind their own name. It is the
                // point of choosing one.
                .background(theme.banner)
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(contentAlignment = Alignment.Center) {
                AvatarWithFrame(
                    // The file that was just picked wins over the address it
                    // was uploaded to: it is the same picture and it is
                    // already on this phone, so the change shows the moment it
                    // is made rather than a download later.
                    // Then the copy saved on this phone, then the address:
                    // the saved one is there instantly and offline, where
                    // the address may have expired and has to be fetched.
                    avatarUrl = pendingAvatar ?: savedAvatar ?: user.avatar,
                    frame = frame,
                    size = 88.dp,
                    // One avatar, large, on a screen with nothing else moving:
                    // this is exactly the case frames are animated for.
                    animate = true,
                    contentDescription = stringResource(R.string.profile_change_photo),
                    modifier = Modifier.clickable(enabled = !uploading) {
                        pickImage.launch("image/*")
                    },
                )

                // Over the picture rather than beside it: the picture is the
                // button, and a separate control would need explaining.
                if (uploading) {
                    CircularProgressIndicator(
                        Modifier.size(88.dp).padding(10.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = CircleShape,
                        modifier = Modifier.align(Alignment.BottomEnd),
                    ) {
                        Icon(
                            Icons.Filled.PhotoCamera,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(22.dp).padding(4.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.width(16.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    user.displayName.ifBlank { user.username },
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(user.email, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                if (user.isAdmin) {
                    Spacer(Modifier.height(4.dp))
                    AssistChip(onClick = {}, label = { Text(stringResource(R.string.nav_admin)) })
                }
            }
        }

        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(4.dp))

            PointsCard(wallet = wallet, theme = theme, onShop = onFrameShop)

            RankCard(wallet = wallet, theme = theme, onLeaderboard = onLeaderboard)

            ThemePalette(selected = themeSlug, onChoose = viewModel::chooseTheme)

            // AnimehTok's own numbers, in their own card. Not three more rows
            // in the one above: a short is not an episode, scrolling is not
            // watch time, and none of it is worth a point — so putting these
            // beside "izlenen bölüm" would be saying the opposite.
            ShortsProfileCard(onOpenFeed = onShorts, onOpenMine = onShorts, onEditProfile = onEditTokProfile)
        }

        stats?.let { current ->
            StatGroup(title = "Anime", kind = com.animeh.app.domain.KIND_ANIME) {
                StatCard(
                    value = current.episodesCompleted.toString(),
                    label = stringResource(R.string.profile_episodes_watched),
                    modifier = Modifier.weight(1f),
                )
                StatCard(
                    value = formatWatched(current.secondsWatched),
                    label = stringResource(R.string.profile_time_watched),
                    modifier = Modifier.weight(1f),
                )
                StatCard(
                    value = current.worksCompleted.toString(),
                    label = stringResource(R.string.profile_series_completed),
                    modifier = Modifier.weight(1f),
                )
            }

            // Its own row, and only once there is something to say. Reading
            // is counted in chapters and pages; putting it in the row above
            // would mean adding chapters to episodes and pages to hours.
            if (current.manga.any) {
                Spacer(Modifier.height(12.dp))

                StatGroup(title = "Manga", kind = com.animeh.app.domain.KIND_MANGA) {
                    StatCard(
                        value = current.manga.chaptersCompleted.toString(),
                        label = stringResource(R.string.profile_chapters_read),
                        modifier = Modifier.weight(1f),
                    )
                    StatCard(
                        value = current.manga.pagesRead.toString(),
                        label = stringResource(R.string.profile_pages_read),
                        modifier = Modifier.weight(1f),
                    )
                    StatCard(
                        value = current.manga.worksCompleted.toString(),
                        label = stringResource(R.string.profile_manga_completed),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (current.novel.any) {
                Spacer(Modifier.height(12.dp))

                StatGroup(title = "Roman", kind = com.animeh.app.domain.KIND_NOVEL) {
                    StatCard(
                        value = current.novel.chaptersCompleted.toString(),
                        label = stringResource(R.string.profile_novel_chapters_read),
                        modifier = Modifier.weight(1f),
                    )
                    StatCard(
                        value = (current.novel.secondsRead / 3600).toString(),
                        label = stringResource(R.string.profile_novel_hours),
                        modifier = Modifier.weight(1f),
                    )
                    StatCard(
                        value = current.novel.worksCompleted.toString(),
                        label = stringResource(R.string.profile_novel_completed),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        stats?.let { current ->
            Spacer(Modifier.height(12.dp))
            BadgesCard(
                badges = remember(current) { com.animeh.app.domain.Badges.from(current) },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        Spacer(Modifier.height(20.dp))

        ListItem(
            headlineContent = { Text("Özetin") },
            supportingContent = { Text("Bu ay ve bu yıl ne izledin, ne okudun; paylaşılabilir kart") },
            leadingContent = { Icon(Icons.Filled.Insights, null) },
            modifier = Modifier.clickable(onClick = onRecap),
        )

        // The public half of the profile is a separate screen because it is
        // the one other people see: editing what is on it and reading it are
        // the same view, so what you set is exactly what they get.
        ListItem(
            headlineContent = { Text(stringResource(R.string.profile_public_view)) },
            leadingContent = { Icon(Icons.Filled.Person, null) },
            modifier = Modifier.clickable { onPublicProfile(user.id) },
        )

        ListItem(
            headlineContent = { Text(stringResource(R.string.friends_title)) },
            leadingContent = { Icon(Icons.Filled.People, null) },
            modifier = Modifier.clickable(onClick = onFriends),
        )

        ListItem(
            headlineContent = { Text(stringResource(R.string.profile_settings)) },
            leadingContent = { Icon(Icons.Filled.Settings, null) },
            modifier = Modifier.clickable(onClick = onSettings),
        )

        ListItem(
            headlineContent = { Text(stringResource(R.string.profile_change_password)) },
            leadingContent = { Icon(Icons.Filled.Lock, null) },
            modifier = Modifier.clickable(onClick = onChangePassword),
        )

        ListItem(
            headlineContent = {
                Text(stringResource(R.string.auth_logout), color = MaterialTheme.colorScheme.error)
            },
            leadingContent = {
                Icon(Icons.AutoMirrored.Filled.Logout, null, tint = MaterialTheme.colorScheme.error)
            },
            modifier = Modifier.clickable(onClick = viewModel::logout),
        )

        Spacer(Modifier.height(32.dp))
    }
}

/**
 * One shelf's numbers: the shelf's name in its colour, then three figures
 * side by side on a single ground.
 *
 * It used to be nine separate tiles of the same size — the dashboard
 * template — which made the three shelves indistinguishable and the page a
 * wall of boxes.
 */
@Composable
private fun StatGroup(title: String, kind: String, content: @Composable RowScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = MaterialTheme.shapes.medium,
        color = SurfaceCard,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                color = com.animeh.app.ui.theme.kindAccent(kind),
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), content = content)
        }
    }
}

@Composable
private fun RowScope.StatCard(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
        )
    }
}
