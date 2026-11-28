package com.animeh.app.ui.screens.shorts.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.animeh.app.R
import com.animeh.app.data.remote.dto.ShortCommentDto
import com.animeh.app.data.remote.dto.ShortDto
import com.animeh.app.ui.screens.shorts.ShortCommentsViewModel
import com.animeh.app.ui.screens.shorts.TokIcons
import com.animeh.app.ui.screens.shorts.theme.TokColors
import com.animeh.app.ui.screens.shorts.theme.TokDims
import com.animeh.app.ui.screens.shorts.tokCount

/**
 * The comments sheet: seventy per cent of the screen, dark, "N yorum" with a
 * sort switch and a close button; replies folded under "N yanıtı görüntüle";
 * the creator's own comments marked; a row of quick emoji over the input.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TokCommentsSheet(
    short: ShortDto,
    onDismiss: () -> Unit,
    onCounted: (Long) -> Unit,
    onCreator: (Long) -> Unit,
    viewModel: ShortCommentsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(short.id) { viewModel.open(short.id) }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }

    var draft by rememberSaveable(short.id) { mutableStateOf("") }
    var reportFor by remember { mutableStateOf<ShortCommentDto?>(null) }
    val reportThanks = stringResource(R.string.tok_report_sent)
    val canWrite = state.commentsEnabled && short.allowComments
    val setDraft: (String) -> Unit = { text ->
        draft = text.take(COMMENT_MAX)
        viewModel.suggest(mentionQuery(draft))
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val send = {
        if (draft.isNotBlank() && !state.sending) {
            viewModel.send(draft, onCounted)
            draft = ""
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = TokColors.Sheet,
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
        dragHandle = null,
    ) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(TokDims.CommentSheetFraction)) {
            Column(Modifier.fillMaxSize().imePadding()) {
                // Header: sort on the left, count in the middle, close on the right.
                Box(Modifier.fillMaxWidth().height(48.dp)) {
                    Text(
                        if (state.sort == SORT_NEW) {
                            stringResource(R.string.tok_comments_sort_new)
                        } else {
                            stringResource(R.string.tok_comments_sort_top)
                        } + " ⌄",
                        fontSize = 12.sp,
                        color = TokColors.Muted,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .clickable { viewModel.setSort(if (state.sort == SORT_NEW) SORT_TOP else SORT_NEW) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    Text(
                        stringResource(R.string.tok_comments_count, tokCount(state.total).ifBlank { "0" }),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterEnd)) {
                        Icon(TokIcons.Close, stringResource(R.string.cancel), Modifier.size(18.dp))
                    }
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        state.loading -> CircularProgressIndicator(
                            color = Color.White,
                            modifier = Modifier.align(Alignment.Center).size(28.dp),
                        )

                        state.comments.isEmpty() -> Text(
                            stringResource(R.string.tok_comment_empty),
                            color = TokColors.Muted,
                            modifier = Modifier.align(Alignment.Center),
                        )

                        else -> LazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(state.comments, key = { it.id }) { comment ->
                                CommentThread(
                                    comment = comment,
                                    creatorId = short.creator.id,
                                    replies = state.replies[comment.id].orEmpty(),
                                    expanded = comment.id in state.expanded,
                                    onToggleReplies = { viewModel.toggleReplies(comment) },
                                    onLike = viewModel::toggleLike,
                                    onReply = viewModel::replyTo,
                                    onDelete = { viewModel.delete(it, onCounted) },
                                    onAuthor = onCreator,
                                    actions = CommentActions(
                                        canPin = short.isMine,
                                        onPin = viewModel::togglePin,
                                        onDislike = viewModel::toggleDislike,
                                        onReport = { reportFor = it },
                                    ),
                                )
                            }
                        }
                    }
                }

                state.replyingTo?.let { parent ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(Color.White.copy(alpha = 0.05f))
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "@${parent.author.username} · ${stringResource(R.string.tok_reply)}",
                            fontSize = 12.sp,
                            color = TokColors.Muted,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { viewModel.replyTo(null) }, modifier = Modifier.size(32.dp)) {
                            Icon(TokIcons.Close, stringResource(R.string.cancel), Modifier.size(14.dp))
                        }
                    }
                }

                if (!canWrite) {
                    Text(
                        stringResource(R.string.tok_comments_off),
                        color = TokColors.Muted,
                        fontSize = 14.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(16.dp),
                    )
                } else {
                    // "@…" being typed: the people it could be, one tap to fill in.
                    if (state.suggestions.isNotEmpty()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.suggestions.forEach { person ->
                                Row(
                                    Modifier
                                        .background(TokColors.Divider, RoundedCornerShape(16.dp))
                                        .clickable { setDraft(completeMention(draft, person.username)) }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AsyncImage(
                                        model = person.avatar,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(22.dp).clip(CircleShape),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("@" + person.username, fontSize = 13.sp)
                                }
                            }
                        }
                    }

                    // Quick emoji, then the input.
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        quickEmojis().forEach { emoji ->
                            Text(
                                emoji,
                                fontSize = 22.sp,
                                modifier = Modifier.clip(CircleShape).clickable { setDraft(draft + emoji) }.padding(4.dp),
                            )
                        }
                    }

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(start = 12.dp, end = 6.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .weight(1f)
                                .background(TokColors.Divider, RoundedCornerShape(20.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            if (draft.isEmpty()) {
                                Text(stringResource(R.string.tok_comment_hint), color = TokColors.Muted, fontSize = 14.sp)
                            }
                            BasicTextField(
                                value = draft,
                                onValueChange = setDraft,
                                textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                cursorBrush = SolidColor(TokColors.Red),
                                maxLines = 4,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(onSend = { send() }),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        IconButton(onClick = { send() }, enabled = draft.isNotBlank() && !state.sending) {
                            Icon(
                                TokIcons.Send,
                                stringResource(R.string.tok_comment_send),
                                tint = if (draft.isNotBlank()) TokColors.Red else TokColors.Muted,
                            )
                        }
                    }
                }
            }

            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }

    reportFor?.let { comment ->
        TokReportSheet(
            onDismiss = { reportFor = null },
            onReason = { reason -> viewModel.report(comment, reason, reportThanks) },
        )
    }
}

/** What a comment's own row can do beyond like/reply/delete. */
class CommentActions(
    /** The viewer made the video: top-level comments can be pinned. */
    val canPin: Boolean,
    val onPin: (ShortCommentDto) -> Unit,
    val onDislike: (ShortCommentDto) -> Unit,
    val onReport: (ShortCommentDto) -> Unit,
)

private val MENTION_AT_END = Regex("(?:^|\\s)@([\\p{L}\\p{N}_.-]{1,30})$")

/** The name after a trailing "@", or null when the draft does not end in one. */
internal fun mentionQuery(draft: String): String? = MENTION_AT_END.find(draft)?.groupValues?.get(1)

/** The draft with its trailing "@…" replaced by the chosen username. */
internal fun completeMention(draft: String, username: String): String {
    val query = mentionQuery(draft) ?: return draft
    return draft.dropLast(query.length) + username + " "
}

private const val SORT_TOP = "top"
private const val SORT_NEW = "new"

/** Matches the server's limit. */
private const val COMMENT_MAX = 1000

@Composable
private fun CommentThread(
    comment: ShortCommentDto,
    creatorId: Long,
    replies: List<ShortCommentDto>,
    expanded: Boolean,
    onToggleReplies: () -> Unit,
    onLike: (ShortCommentDto) -> Unit,
    onReply: (ShortCommentDto) -> Unit,
    onDelete: (ShortCommentDto) -> Unit,
    onAuthor: (Long) -> Unit,
    actions: CommentActions,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        CommentBody(comment, creatorId, avatar = 36, onLike, { onReply(comment) }, onDelete, onAuthor, actions)

        if (expanded) {
            replies.forEach { reply ->
                Box(Modifier.padding(start = 46.dp, top = 10.dp)) {
                    CommentBody(reply, creatorId, avatar = 24, onLike, { onReply(comment) }, onDelete, onAuthor, actions)
                }
            }
        }

        if (comment.replyCount > 0) {
            Row(
                Modifier.padding(start = 46.dp, top = 8.dp).clickable(onClick = onToggleReplies),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(20.dp).height(1.dp).background(TokColors.Muted.copy(alpha = 0.5f)))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (expanded) {
                        stringResource(R.string.tok_replies_hide) + " ⌃"
                    } else {
                        stringResource(R.string.tok_replies_view, comment.replyCount.toInt()) + " ⌄"
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TokColors.Muted,
                )
            }
        }
    }
}

@Composable
private fun CommentBody(
    comment: ShortCommentDto,
    creatorId: Long,
    avatar: Int,
    onLike: (ShortCommentDto) -> Unit,
    onReply: () -> Unit,
    onDelete: (ShortCommentDto) -> Unit,
    onAuthor: (Long) -> Unit,
    actions: CommentActions,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val canPin = actions.canPin && comment.parentId == 0L
    val ago = remember(comment.createdAt) { tokAgo(comment.createdAt, System.currentTimeMillis()) }

    Row(verticalAlignment = Alignment.Top) {
        AsyncImage(
            model = comment.author.avatar,
            contentDescription = comment.author.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(avatar.dp)
                .clip(CircleShape)
                .background(TokColors.Divider)
                .clickable { onAuthor(comment.author.id) },
        )

        Spacer(Modifier.width(10.dp))

        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    comment.author.displayName.ifBlank { comment.author.username },
                    fontSize = 13.sp,
                    color = TokColors.Muted,
                    maxLines = 1,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (creatorId != 0L && comment.author.id == creatorId) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.tok_comment_creator),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TokColors.Red,
                        modifier = Modifier
                            .background(TokColors.Red.copy(alpha = 0.15f), RoundedCornerShape(3.dp))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
            if (comment.pinned || comment.creatorLiked) {
                Text(
                    listOfNotNull(
                        stringResource(R.string.tok_comment_pinned).takeIf { comment.pinned },
                        stringResource(R.string.tok_comment_creator_liked).takeIf { comment.creatorLiked },
                    ).joinToString(" · "),
                    fontSize = 11.sp,
                    color = TokColors.Muted,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(comment.body, fontSize = 15.sp, color = Color.White, lineHeight = 20.sp)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (ago != null) {
                    Text(ago, fontSize = 12.sp, color = TokColors.Muted)
                    Spacer(Modifier.width(14.dp))
                }
                Text(
                    stringResource(R.string.tok_reply),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TokColors.Muted,
                    modifier = Modifier.clickable(onClick = onReply),
                )
                Spacer(Modifier.width(14.dp))
                Text(
                    stringResource(R.string.tok_comment_dislike),
                    fontSize = 12.sp,
                    fontWeight = if (comment.disliked) FontWeight.Bold else FontWeight.Normal,
                    color = if (comment.disliked) Color.White else TokColors.Muted,
                    modifier = Modifier.clickable { actions.onDislike(comment) },
                )
                if (comment.isMine) {
                    Spacer(Modifier.width(14.dp))
                    Text(
                        stringResource(R.string.delete),
                        fontSize = 12.sp,
                        color = TokColors.Muted,
                        modifier = Modifier.clickable { onDelete(comment) },
                    )
                }
                if (canPin || !comment.isMine) {
                    Box {
                        Text(
                            "⋯",
                            fontSize = 14.sp,
                            color = TokColors.Muted,
                            modifier = Modifier.clickable { menuOpen = true }.padding(horizontal = 10.dp),
                        )
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            if (canPin) {
                                DropdownMenuItem(
                                    text = {
                                        Text(stringResource(if (comment.pinned) R.string.tok_comment_unpin else R.string.tok_comment_pin))
                                    },
                                    onClick = { menuOpen = false; actions.onPin(comment) },
                                )
                            }
                            if (!comment.isMine) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.tok_comment_report)) },
                                    onClick = { menuOpen = false; actions.onReport(comment) },
                                )
                            }
                        }
                    }
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(start = 8.dp).clickable { onLike(comment) },
        ) {
            Icon(
                if (comment.liked) TokIcons.Heart else TokIcons.HeartOutline,
                stringResource(R.string.tok_like),
                tint = if (comment.liked) TokColors.Red else TokColors.Muted,
                modifier = Modifier.size(18.dp),
            )
            if (comment.likeCount > 0) {
                Text(tokCount(comment.likeCount), fontSize = 11.sp, color = TokColors.Muted)
            }
        }
    }
}
