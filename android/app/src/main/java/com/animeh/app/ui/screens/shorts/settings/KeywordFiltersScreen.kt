package com.animeh.app.ui.screens.shorts.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.animeh.app.R
import com.animeh.app.core.AppResult
import com.animeh.app.core.DataChanges
import com.animeh.app.core.Staleness
import com.animeh.app.core.explain
import com.animeh.app.data.remote.dto.ShortKeywordFilterDto
import com.animeh.app.data.repository.ShortsRepository
import com.animeh.app.ui.components.OnResumed
import com.animeh.app.ui.screens.shorts.TokIcons
import com.animeh.app.ui.screens.shorts.profile.TokEmptyMessage
import com.animeh.app.ui.screens.shorts.theme.TokColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

/** Maximum number of keyword filters per user (matches server limit). */
const val MAX_KEYWORD_FILTERS = 50

/** Maximum characters per keyword filter (matches server limit). */
const val MAX_KEYWORD_LENGTH = 40

enum class KeywordValidationError {
    NONE,
    EMPTY,
    TOO_LONG,
    LIMIT_REACHED,
    DUPLICATE,
}

private val TURKISH_LOCALE = Locale("tr", "TR")
private val MULTI_WHITESPACE = Regex("\\s+")

/** Normalises a keyword filter using Turkish-safe lowercase and whitespace collapsing (matches server `FeedScore::normalise_keyword`). */
fun normaliseKeywordFilter(raw: String): String =
    raw.trim().replace(MULTI_WHITESPACE, " ").lowercase(TURKISH_LOCALE)

/** Pure validator enforcing the 50-filter and 40-char limits plus Turkish-safe deduplication. */
fun validateKeywordFilter(
    raw: String,
    existing: List<ShortKeywordFilterDto>,
    maxCount: Int = MAX_KEYWORD_FILTERS,
    maxLength: Int = MAX_KEYWORD_LENGTH,
): KeywordValidationError {
    val clean = normaliseKeywordFilter(raw)
    if (clean.isEmpty()) return KeywordValidationError.EMPTY
    if (clean.length > maxLength) return KeywordValidationError.TOO_LONG
    if (existing.any { normaliseKeywordFilter(it.keyword) == clean }) {
        return KeywordValidationError.DUPLICATE
    }
    if (existing.size >= maxCount) return KeywordValidationError.LIMIT_REACHED
    return KeywordValidationError.NONE
}

@Immutable
data class TokKeywordFiltersUiState(
    val input: String = "",
    val items: List<ShortKeywordFilterDto> = emptyList(),
    val loading: Boolean = true,
    val adding: Boolean = false,
    val deletingIds: Set<Long> = emptySet(),
    val failed: Boolean = false,
    val validationError: KeywordValidationError = KeywordValidationError.NONE,
    val addedEvent: Boolean = false,
    val removedEvent: Boolean = false,
    val message: String? = null,
) {
    val atLimit: Boolean get() = items.size >= MAX_KEYWORD_FILTERS
    val canSubmit: Boolean
        get() = !adding && validateKeywordFilter(input, items) == KeywordValidationError.NONE
}

@HiltViewModel
class TokKeywordFiltersViewModel @Inject constructor(
    private val shortsRepository: ShortsRepository,
) : ViewModel() {

    private val staleness = Staleness(maxAgeMillis = 60_000L)
    private val _state = MutableStateFlow(TokKeywordFiltersUiState())
    val state: StateFlow<TokKeywordFiltersUiState> = _state.asStateFlow()

    init {
        load()
        viewModelScope.launch { DataChanges.events.collect { staleness.invalidate() } }
        viewModelScope.launch { shortsRepository.changed.collect { staleness.invalidate() } }
    }

    fun onResumed() {
        if (staleness.isStale) load(silent = true)
    }

    fun refresh() = load(silent = false)

    fun setInput(raw: String) {
        _state.update {
            it.copy(
                input = raw.take(MAX_KEYWORD_LENGTH),
                validationError = KeywordValidationError.NONE,
            )
        }
    }

    fun add() {
        val current = _state.value
        if (current.adding) return
        val error = validateKeywordFilter(current.input, current.items)
        if (error != KeywordValidationError.NONE) {
            _state.update { it.copy(validationError = error) }
            return
        }

        val clean = normaliseKeywordFilter(current.input)
        _state.update { it.copy(adding = true, validationError = KeywordValidationError.NONE) }

        viewModelScope.launch {
            when (val result = shortsRepository.addKeywordFilter(clean)) {
                is AppResult.Success -> {
                    DataChanges.notify(DataChanges.Kind.LIBRARY)
                    _state.update { st ->
                        val deduped = st.items.filterNot {
                            it.id == result.data.id || normaliseKeywordFilter(it.keyword) == normaliseKeywordFilter(result.data.keyword)
                        }
                        st.copy(
                            input = "",
                            items = listOf(result.data) + deduped,
                            adding = false,
                            addedEvent = true,
                        )
                    }
                }
                is AppResult.Failure -> _state.update {
                    it.copy(adding = false, message = result.error.explain())
                }
            }
        }
    }

    fun delete(filter: ShortKeywordFilterDto) {
        if (filter.id in _state.value.deletingIds) return
        _state.update { it.copy(deletingIds = it.deletingIds + filter.id) }

        viewModelScope.launch {
            val result = shortsRepository.deleteKeywordFilter(
                id = filter.id.takeIf { it > 0L },
                keyword = filter.keyword.takeIf { it.isNotBlank() },
            )
            when (result) {
                is AppResult.Success -> {
                    DataChanges.notify(DataChanges.Kind.LIBRARY)
                    _state.update { st ->
                        st.copy(
                            items = st.items.filterNot { it.id == filter.id && it.keyword == filter.keyword },
                            deletingIds = st.deletingIds - filter.id,
                            removedEvent = true,
                        )
                    }
                }
                is AppResult.Failure -> _state.update { st ->
                    st.copy(deletingIds = st.deletingIds - filter.id, message = result.error.explain())
                }
            }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }
    fun addedShown() = _state.update { it.copy(addedEvent = false) }
    fun removedShown() = _state.update { it.copy(removedEvent = false) }

    private fun load(silent: Boolean = false) {
        if (!silent) {
            _state.update { it.copy(loading = it.items.isEmpty(), failed = false) }
        }
        viewModelScope.launch {
            when (val result = shortsRepository.keywordFilters()) {
                is AppResult.Success -> {
                    staleness.loaded()
                    _state.update { it.copy(items = result.data, loading = false, failed = false) }
                }
                is AppResult.Failure -> _state.update { st ->
                    st.copy(
                        loading = false,
                        failed = st.items.isEmpty(),
                        message = if (!silent) result.error.explain() else st.message,
                    )
                }
            }
        }
    }
}

@Composable
fun TokKeywordFiltersScreen(
    onBack: () -> Unit,
    viewModel: TokKeywordFiltersViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    OnResumed(viewModel::onResumed)

    val addedMsg = stringResource(R.string.tok_keywords_added)
    val removedMsg = stringResource(R.string.tok_keywords_removed)
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }
    LaunchedEffect(state.addedEvent) {
        if (state.addedEvent) {
            snackbar.showSnackbar(addedMsg)
            viewModel.addedShown()
        }
    }
    LaunchedEffect(state.removedEvent) {
        if (state.removedEvent) {
            snackbar.showSnackbar(removedMsg)
            viewModel.removedShown()
        }
    }

    Scaffold(
        containerColor = Color.Black,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(TokIcons.Back, contentDescription = stringResource(R.string.tok_common_back))
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.tok_keywords_title),
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                    )
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(Color.Black),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TokColors.Sheet)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.tok_keywords_desc),
                        color = TokColors.Muted,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.tok_keywords_count, state.items.size, MAX_KEYWORD_FILTERS),
                        color = if (state.atLimit) TokColors.Red else TokColors.Cyan,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = state.input,
                        onValueChange = viewModel::setInput,
                        singleLine = true,
                        enabled = !state.adding && !state.atLimit,
                        placeholder = { Text(stringResource(R.string.tok_keywords_hint), color = TokColors.Muted, fontSize = 14.sp) },
                        supportingText = {
                            val errRes = when (state.validationError) {
                                KeywordValidationError.EMPTY -> R.string.tok_keywords_err_empty
                                KeywordValidationError.TOO_LONG -> R.string.tok_keywords_err_too_long
                                KeywordValidationError.LIMIT_REACHED -> R.string.tok_keywords_err_limit
                                KeywordValidationError.DUPLICATE -> R.string.tok_keywords_err_duplicate
                                KeywordValidationError.NONE -> null
                            }
                            if (errRes != null) {
                                Text(stringResource(errRes), color = TokColors.Red)
                            } else {
                                Text("${state.input.trim().length} / $MAX_KEYWORD_LENGTH", color = TokColors.Muted)
                            }
                        },
                        isError = state.validationError != KeywordValidationError.NONE,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { viewModel.add() }),
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = TokColors.Red,
                            unfocusedBorderColor = TokColors.Divider,
                            cursorColor = TokColors.Red,
                        ),
                        modifier = Modifier.weight(1f),
                    )

                    Button(
                        onClick = viewModel::add,
                        enabled = state.canSubmit,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TokColors.Red,
                            contentColor = Color.White,
                            disabledContainerColor = TokColors.Divider,
                            disabledContentColor = TokColors.Muted,
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .height(50.dp),
                    ) {
                        if (state.adding) {
                            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Text(stringResource(R.string.tok_keywords_add), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            HorizontalDivider(color = TokColors.Divider)

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    state.loading && state.items.isEmpty() -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = TokColors.Red)
                        }
                    }

                    state.failed && state.items.isEmpty() -> {
                        TokEmptyMessage(
                            message = stringResource(R.string.tok_common_load_failed),
                            actionLabel = stringResource(R.string.tok_common_retry),
                            onAction = viewModel::refresh,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }

                    state.items.isEmpty() -> {
                        TokEmptyMessage(
                            message = stringResource(R.string.tok_keywords_empty),
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }

                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(state.items, key = { "${it.id}-${it.keyword}" }) { filter ->
                                val deleting = filter.id in state.deletingIds
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(TokColors.Sheet)
                                        .border(1.dp, TokColors.Divider, RoundedCornerShape(10.dp))
                                        .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = filter.keyword,
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        onClick = { viewModel.delete(filter) },
                                        enabled = !deleting,
                                    ) {
                                        if (deleting) {
                                            CircularProgressIndicator(
                                                color = TokColors.Red,
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                            )
                                        } else {
                                            Icon(
                                                imageVector = TokIcons.Trash,
                                                contentDescription = stringResource(R.string.tok_studio_delete),
                                                tint = TokColors.Muted,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
