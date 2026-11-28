package com.animeh.app.ui.screens.shorts.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.animeh.app.R
import com.animeh.app.data.remote.dto.ShortDto
import com.animeh.app.ui.screens.shorts.TokIcons
import com.animeh.app.ui.screens.shorts.theme.TokColors

/**
 * One action in the long-press menu's icon grid. Kept as data so later tasks
 * (save to device, repost, copy link) add a row without touching the layout.
 */
data class TokMenuAction(
    val icon: ImageVector,
    val label: String,
    val tint: Color = Color.White,
    val onClick: () -> Unit,
)

/** One row in the menu's lower list. */
data class TokMenuRow(
    val label: String,
    val hint: String? = null,
    val danger: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * The sheet a long press in the middle of a video opens. The video is paused
 * by the caller while this is up.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TokLongPressSheet(
    short: ShortDto,
    prefs: TokPlaybackPrefs,
    onDismiss: () -> Unit,
    onFavorite: () -> Unit,
    onSpeed: (Float) -> Unit,
    onClean: () -> Unit,
    onAutoScroll: (Boolean) -> Unit,
    onDataSaver: (Boolean) -> Unit,
    extraActions: List<TokMenuAction> = emptyList(),
    extraRows: List<TokMenuRow> = emptyList(),
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = TokColors.Sheet,
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 8.dp)) {
            val actions = buildList {
                add(
                    TokMenuAction(
                        icon = TokIcons.Bookmark,
                        label = stringResource(if (short.saved) R.string.tok_menu_unfavorite else R.string.tok_menu_favorite),
                        tint = if (short.saved) TokColors.Saved else Color.White,
                        onClick = { onFavorite(); onDismiss() },
                    )
                )
                addAll(extraActions)
            }

            // Up to six actions: wider than a phone, so the row scrolls.
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                actions.forEach { action -> GridAction(action) }
            }

            HorizontalDivider(color = TokColors.Divider)

            Text(
                stringResource(R.string.tok_menu_speed),
                fontSize = 15.sp,
                modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 8.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TOK_SPEEDS.forEach { speed ->
                    val selected = speed == prefs.speed
                    Box(
                        Modifier
                            .weight(1f)
                            .height(36.dp)
                            .background(
                                if (selected) Color.White else Color.White.copy(alpha = 0.08f),
                                RoundedCornerShape(8.dp),
                            )
                            .clickable { onSpeed(speed) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            speedLabel(speed),
                            color = if (selected) Color.Black else Color.White,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 14.sp,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            ListRow(stringResource(R.string.tok_menu_clean), onClick = { onClean(); onDismiss() })
            SwitchRow(
                label = stringResource(R.string.tok_menu_auto_scroll),
                hint = stringResource(R.string.tok_menu_auto_scroll_hint),
                checked = prefs.autoScroll,
                onChange = onAutoScroll,
            )
            SwitchRow(
                label = stringResource(R.string.tok_menu_data_saver),
                hint = stringResource(R.string.tok_menu_data_saver_hint),
                checked = prefs.dataSaver,
                onChange = onDataSaver,
            )
            extraRows.forEach { row ->
                ListRow(row.label, row.hint, row.danger, onClick = { row.onClick(); onDismiss() })
            }
        }
    }
}

/** 0.5x, 1x, 1.5x, 2x. */
fun speedLabel(speed: Float): String =
    (if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString()) + "x"

@Composable
private fun GridAction(action: TokMenuAction) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(64.dp).clickable(onClick = action.onClick),
    ) {
        Box(
            Modifier.size(48.dp).background(Color.White.copy(alpha = 0.1f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(action.icon, null, tint = action.tint, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(action.label, fontSize = 11.sp, color = Color.White, maxLines = 2, lineHeight = 13.sp)
    }
}

@Composable
private fun ListRow(label: String, hint: String? = null, danger: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Text(label, fontSize = 15.sp, color = if (danger) TokColors.Red else Color.White)
        if (hint != null) Text(hint, fontSize = 12.sp, color = TokColors.Muted)
    }
}

@Composable
private fun SwitchRow(label: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp)
            Text(hint, fontSize = 12.sp, color = TokColors.Muted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = TokColors.Red, checkedThumbColor = Color.White),
        )
    }
}
