package com.animeh.app.ui.screens.admin

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.animeh.app.R
import com.animeh.app.core.AppResult
import com.animeh.app.core.UiState
import com.animeh.app.core.dataOrNull
import com.animeh.app.core.explain
import com.animeh.app.data.remote.dto.ShortDto
import com.animeh.app.data.remote.dto.ShortReportItemDto
import com.animeh.app.data.repository.AdminRepository
import com.animeh.app.data.repository.ShortsLibraryRepository
import com.animeh.app.ui.components.EmptyState
import com.animeh.app.ui.components.ErrorState
import com.animeh.app.ui.theme.StatusError
import com.animeh.app.ui.theme.StatusWarning
import com.animeh.app.ui.theme.SurfaceCard
import com.animeh.app.ui.theme.SurfaceOverlay
import com.animeh.app.ui.theme.TextMuted
import com.animeh.app.ui.theme.TextSecondary
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

private enum class AdminShortsTab {
    Videos,
    Reports,
}

enum class AdminReportFilter {
    Open,
    Closed,
}

/**
 * AnimehTok, from the moderation side.
 *
 * Tab 1 lists every video including unpublished ones with direct takedown.
 * Tab 2 ("Şikâyetler") lists reported shorts and comments from
 * [ShortsLibraryRepository.adminReports] with Open/Closed filter chips and
 * dismiss / confirmed-remove actions via [ShortsLibraryRepository.resolveReport].
 */
@HiltViewModel
class AdminShortsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: AdminRepository,
    private val libraryRepository: ShortsLibraryRepository,
) : ViewModel() {

    private val _state = MutableStateFlow<UiState<List<ShortDto>>>(UiState.Loading)
    val state: StateFlow<UiState<List<ShortDto>>> = _state.asStateFlow()

    private val _reportFilter = MutableStateFlow(AdminReportFilter.Open)
    val reportFilter: StateFlow<AdminReportFilter> = _reportFilter.asStateFlow()

    private val _reportsState = MutableStateFlow<UiState<List<ShortReportItemDto>>>(UiState.Loading)
    val reportsState: StateFlow<UiState<List<ShortReportItemDto>>> = _reportsState.asStateFlow()

    private val _resolvingIds = MutableStateFlow<Set<Long>>(emptySet())
    val resolvingIds: StateFlow<Set<Long>> = _resolvingIds.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var reportsJob: Job? = null

    init {
        load()
        loadReports()
    }

    fun load() {
        _state.value = UiState.Loading

        viewModelScope.launch {
            when (val result = repository.shorts()) {
                is AppResult.Success -> {
                    val items = result.data.items
                    _state.value = if (items.isEmpty()) UiState.Empty else UiState.Success(items)
                }

                is AppResult.Failure -> _state.value = UiState.Error(result.error)
            }
        }
    }

    fun delete(short: ShortDto) {
        viewModelScope.launch {
            when (val result = repository.deleteShort(short.id)) {
                is AppResult.Success -> {
                    val left = _state.value.dataOrNull.orEmpty()
                        .filterNot { it.id == short.id }

                    _state.value = if (left.isEmpty()) UiState.Empty else UiState.Success(left)
                }

                is AppResult.Failure -> _message.value = result.error.explain()
            }
        }
    }

    fun selectReportFilter(filter: AdminReportFilter) {
        if (_reportFilter.value == filter && _reportsState.value !is UiState.Error) return
        _reportFilter.value = filter
        loadReports(filter)
    }

    fun loadReports(filter: AdminReportFilter = _reportFilter.value) {
        reportsJob?.cancel()
        _reportsState.value = UiState.Loading

        reportsJob = viewModelScope.launch {
            when (filter) {
                AdminReportFilter.Open -> {
                    when (val result = libraryRepository.adminReports(ShortsLibraryRepository.REPORT_STATUS_OPEN)) {
                        is AppResult.Success -> {
                            val items = result.data.items
                            _reportsState.value = if (items.isEmpty()) UiState.Empty else UiState.Success(items)
                        }

                        is AppResult.Failure -> _reportsState.value = UiState.Error(result.error)
                    }
                }

                AdminReportFilter.Closed -> {
                    val (dismissedRes, removedRes) = coroutineScope {
                        val d = async { libraryRepository.adminReports(ShortsLibraryRepository.REPORT_STATUS_DISMISSED) }
                        val r = async { libraryRepository.adminReports(ShortsLibraryRepository.REPORT_STATUS_REMOVED) }
                        d.await() to r.await()
                    }

                    val merged = mutableListOf<ShortReportItemDto>()
                    var firstError: com.animeh.app.core.AppError? = null

                    when (dismissedRes) {
                        is AppResult.Success -> merged += dismissedRes.data.items
                        is AppResult.Failure -> firstError = dismissedRes.error
                    }
                    when (removedRes) {
                        is AppResult.Success -> merged += removedRes.data.items
                        is AppResult.Failure -> if (firstError == null) firstError = removedRes.error
                    }

                    if (merged.isEmpty() && firstError != null) {
                        _reportsState.value = UiState.Error(firstError)
                    } else {
                        val sorted = merged
                            .distinctBy { it.id }
                            .sortedWith(
                                compareByDescending<ShortReportItemDto> { it.createdAt }
                                    .thenByDescending { it.id }
                            )
                        _reportsState.value = if (sorted.isEmpty()) UiState.Empty else UiState.Success(sorted)
                    }
                }
            }
        }
    }

    fun resolveReport(report: ShortReportItemDto, action: String) {
        if (report.id in _resolvingIds.value) return
        _resolvingIds.update { it + report.id }

        viewModelScope.launch {
            val result = libraryRepository.resolveReport(report.id, action)
            _resolvingIds.update { it - report.id }

            when (result) {
                is AppResult.Success -> {
                    if (_reportFilter.value == AdminReportFilter.Open) {
                        val current = _reportsState.value.dataOrNull.orEmpty()
                        val remaining = if (action == ShortsLibraryRepository.RESOLVE_REMOVE) {
                            current.filterNot {
                                it.targetKind == report.targetKind && it.targetId == report.targetId
                            }
                        } else {
                            current.filterNot { it.id == report.id }
                        }
                        _reportsState.value = if (remaining.isEmpty()) UiState.Empty else UiState.Success(remaining)
                    }

                    if (action == ShortsLibraryRepository.RESOLVE_REMOVE && report.targetKind == TARGET_KIND_SHORT) {
                        val leftShorts = _state.value.dataOrNull.orEmpty()
                            .filterNot { it.id == report.targetId }
                        if (_state.value is UiState.Success) {
                            _state.value = if (leftShorts.isEmpty()) UiState.Empty else UiState.Success(leftShorts)
                        }
                    }

                    val msgRes = if (action == ShortsLibraryRepository.RESOLVE_REMOVE) {
                        R.string.tok_admin_report_removed_done
                    } else {
                        R.string.tok_admin_report_dismissed_done
                    }
                    _message.value = context.getString(msgRes)
                }

                is AppResult.Failure -> _message.value = result.error.explain()
            }
        }
    }

    fun messageShown() {
        _message.value = null
    }

    private companion object {
        const val TARGET_KIND_SHORT = "short"
    }
}

@Composable
fun AdminShortsScreen(
    onBack: () -> Unit,
    viewModel: AdminShortsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val reportsState by viewModel.reportsState.collectAsStateWithLifecycle()
    val reportFilter by viewModel.reportFilter.collectAsStateWithLifecycle()
    val resolvingIds by viewModel.resolvingIds.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }

    var activeTab by remember { mutableStateOf(AdminShortsTab.Videos) }
    var confirmDelete by remember { mutableStateOf<ShortDto?>(null) }
    var confirmRemoveReport by remember { mutableStateOf<ShortReportItemDto?>(null) }

    AdminScaffold(
        title = stringResource(R.string.admin_shorts),
        onBack = onBack,
        snackbarHost = snackbar,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = activeTab.ordinal) {
                Tab(
                    selected = activeTab == AdminShortsTab.Videos,
                    onClick = { activeTab = AdminShortsTab.Videos },
                    text = { Text(stringResource(R.string.tok_admin_tab_videos)) },
                )
                Tab(
                    selected = activeTab == AdminShortsTab.Reports,
                    onClick = { activeTab = AdminShortsTab.Reports },
                    text = { Text(stringResource(R.string.tok_admin_tab_reports)) },
                )
            }

            when (activeTab) {
                AdminShortsTab.Videos -> {
                    when (val current = state) {
                        is UiState.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                            CircularProgressIndicator()
                        }

                        is UiState.Error -> ErrorState(
                            error = current.error,
                            onRetry = viewModel::load,
                            modifier = Modifier.fillMaxSize(),
                        )

                        is UiState.Empty -> EmptyState(
                            message = stringResource(R.string.admin_shorts_empty),
                            modifier = Modifier.fillMaxSize(),
                        )

                        is UiState.Success -> LazyColumn(Modifier.fillMaxSize()) {
                            items(current.data, key = { it.id }) { short ->
                                ShortRow(short = short, onDelete = { confirmDelete = short })
                                HorizontalDivider()
                            }
                        }
                    }
                }

                AdminShortsTab.Reports -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = reportFilter == AdminReportFilter.Open,
                            onClick = { viewModel.selectReportFilter(AdminReportFilter.Open) },
                            label = { Text(stringResource(R.string.tok_admin_reports_open)) },
                        )
                        FilterChip(
                            selected = reportFilter == AdminReportFilter.Closed,
                            onClick = { viewModel.selectReportFilter(AdminReportFilter.Closed) },
                            label = { Text(stringResource(R.string.tok_admin_reports_closed)) },
                        )
                    }

                    when (val current = reportsState) {
                        is UiState.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                            CircularProgressIndicator()
                        }

                        is UiState.Error -> ErrorState(
                            error = current.error,
                            onRetry = { viewModel.loadReports(reportFilter) },
                            modifier = Modifier.fillMaxSize(),
                        )

                        is UiState.Empty -> EmptyState(
                            message = stringResource(
                                if (reportFilter == AdminReportFilter.Open) {
                                    R.string.tok_admin_reports_empty_open
                                } else {
                                    R.string.tok_admin_reports_empty_closed
                                }
                            ),
                            icon = Icons.Filled.Flag,
                            modifier = Modifier.fillMaxSize(),
                        )

                        is UiState.Success -> LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(current.data, key = { it.id }) { report ->
                                ShortReportRow(
                                    report = report,
                                    busy = report.id in resolvingIds,
                                    onDismiss = {
                                        viewModel.resolveReport(report, ShortsLibraryRepository.RESOLVE_DISMISS)
                                    },
                                    onRequestRemove = { confirmRemoveReport = report },
                                )
                            }
                        }
                    }
                }
            }
        }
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

    confirmRemoveReport?.let { report ->
        AlertDialog(
            onDismissRequest = { confirmRemoveReport = null },
            title = { Text(stringResource(R.string.tok_admin_report_remove_title)) },
            text = {
                Text(
                    stringResource(
                        if (report.targetKind == "comment") {
                            R.string.tok_admin_report_remove_comment_body
                        } else {
                            R.string.tok_admin_report_remove_short_body
                        }
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRemoveReport = null
                        viewModel.resolveReport(report, ShortsLibraryRepository.RESOLVE_REMOVE)
                    }
                ) { Text(stringResource(R.string.tok_admin_report_remove), color = StatusError) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemoveReport = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun ShortRow(short: ShortDto, onDelete: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(width = 44.dp, height = 68.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(SurfaceOverlay),
            Alignment.Center,
        ) {
            AsyncImage(
                model = short.coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )

            if (!short.published) {
                Icon(
                    Icons.Filled.VisibilityOff,
                    contentDescription = null,
                    tint = StatusError,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(Modifier.weight(1f)) {
            Text(
                short.description.take(70).ifBlank { short.slug },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
            )
            Text(
                "@${short.creator.username} · ${short.viewCount} · ${short.likeCount} · ${short.createdAt.take(10)}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
        }

        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.DeleteOutline, stringResource(R.string.delete), tint = StatusError)
        }
    }
}

@Composable
private fun ShortReportRow(
    report: ShortReportItemDto,
    busy: Boolean,
    onDismiss: () -> Unit,
    onRequestRemove: () -> Unit,
) {
    val isShort = report.targetKind == "short"
    val isOpen = report.status == ShortsLibraryRepository.REPORT_STATUS_OPEN
    val target = report.target

    Surface(color = SurfaceCard, shape = RoundedCornerShape(14.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Top badges: target kind, reason, resolved status + date
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    color = SurfaceOverlay,
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = stringResource(
                            if (isShort) R.string.tok_admin_report_kind_short
                            else R.string.tok_admin_report_kind_comment
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                Surface(
                    color = StatusWarning.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = stringResource(tokReportReasonLabel(report.reason)),
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusWarning,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                if (!isOpen) {
                    val isRemoved = report.status == ShortsLibraryRepository.REPORT_STATUS_REMOVED
                    Surface(
                        color = (if (isRemoved) StatusError else TextMuted).copy(alpha = 0.16f),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (isRemoved) R.string.tok_admin_report_status_removed
                                else R.string.tok_admin_report_status_dismissed
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isRemoved) StatusError else TextSecondary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                Text(
                    text = formatReportDate(report.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                )
            }

            // Target preview: video cover/description or comment excerpt (null when deleted)
            if (isShort) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceOverlay)
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 40.dp, height = 60.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(SurfaceCard),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (target != null && target.coverUrl.isNotBlank()) {
                            AsyncImage(
                                model = target.coverUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Videocam,
                                contentDescription = null,
                                tint = TextMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Spacer(Modifier.width(10.dp))

                    Column(Modifier.weight(1f)) {
                        if (target != null) {
                            Text(
                                text = target.description.ifBlank {
                                    target.slug.ifBlank {
                                        stringResource(R.string.tok_admin_report_target_short_id, report.targetId)
                                    }
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (target.creatorName.isNotBlank()) {
                                    "${target.creatorName} · #${report.targetId}"
                                } else {
                                    "#${report.targetId}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.tok_admin_report_target_short_id, report.targetId),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                            )
                            Text(
                                text = stringResource(R.string.tok_admin_report_target_deleted),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceOverlay)
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.ChatBubbleOutline,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        if (target != null) {
                            Text(
                                text = target.body.ifBlank {
                                    stringResource(R.string.tok_admin_report_target_comment_id, report.targetId)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (target.authorName.isNotBlank()) {
                                    "${target.authorName} · #${report.targetId}"
                                } else {
                                    "#${report.targetId}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.tok_admin_report_target_comment_id, report.targetId),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = TextSecondary,
                            )
                            Text(
                                text = stringResource(R.string.tok_admin_report_target_deleted),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                            )
                        }
                    }
                }
            }

            // Reporter's optional note
            if (report.note.isNotBlank()) {
                Text(
                    text = "\"${report.note}\"",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }

            // Reporter identity
            val reporterName = report.reporter.displayName.ifBlank {
                report.reporter.username.takeIf { it.isNotBlank() }?.let { "@$it" }
                    ?: stringResource(R.string.tok_blocked_unknown_user, report.reporterId)
            }
            Text(
                text = stringResource(R.string.tok_admin_report_by, reporterName),
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
            )

            // Actions for open reports
            if (isOpen) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onDismiss,
                        enabled = !busy,
                    ) {
                        Text(stringResource(R.string.tok_admin_report_dismiss))
                    }

                    TextButton(
                        onClick = onRequestRemove,
                        enabled = !busy,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = null,
                            tint = StatusError,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.tok_admin_report_remove),
                            color = StatusError,
                        )
                    }
                }
            }
        }
    }
}

private fun formatReportDate(raw: String): String =
    raw.replace('T', ' ').take(16)

private fun tokReportReasonLabel(value: String): Int = when (value.lowercase()) {
    "spam" -> R.string.tok_report_reason_spam
    "nudity" -> R.string.tok_report_reason_nudity
    "violence" -> R.string.tok_report_reason_violence
    "hate" -> R.string.tok_report_reason_hate
    "harassment" -> R.string.tok_report_reason_harassment
    "spoiler" -> R.string.tok_report_reason_spoiler
    "copyright" -> R.string.tok_report_reason_copyright
    else -> R.string.tok_report_reason_other
}
