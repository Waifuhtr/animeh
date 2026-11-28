package com.animeh.app.ui.screens.shorts.wellbeing

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.animeh.app.R
import com.animeh.app.data.prefs.SettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

private val WellbeingBg = Color(0xFF000000)
private val WellbeingSheet = Color(0xFF121212)
private val WellbeingRed = Color(0xFFFE2C55)
private val WellbeingCyan = Color(0xFF25F4EE)
private val WellbeingMuted = Color(0xFF8A8B8F)

private const val PIN_LENGTH = 4
private const val TICK_INTERVAL_MS = 15_000L

/** Validates that a screen-time PIN is strictly 4 ASCII digits. */
fun isValidScreenTimePin(raw: String): Boolean =
    raw.length == PIN_LENGTH && raw.all { it in '0'..'9' }

/** High-level decision for [TokScreenTimeGate]. */
enum class ScreenTimeGateVerdict {
    Inactive,
    Allowed,
    BreakReminder,
    DailyLimitBlocked,
}

/** Pure gate evaluation helper used by [TokScreenTimeGate] and unit tests. */
fun evaluateScreenTimeGate(
    active: Boolean,
    limitBlocked: Boolean,
    limitUnlocked: Boolean,
    breakDue: Boolean,
): ScreenTimeGateVerdict {
    if (!active) return ScreenTimeGateVerdict.Inactive
    if (limitBlocked && !limitUnlocked) return ScreenTimeGateVerdict.DailyLimitBlocked
    if (breakDue) return ScreenTimeGateVerdict.BreakReminder
    return ScreenTimeGateVerdict.Allowed
}

@Immutable
data class TokScreenTimeUiState(
    val dailyLimitMin: Int = 0,
    val breakEveryMin: Int = 0,
    val pinHash: String = "",
    val usedTodayMin: Int = 0,
    val sessionMin: Int = 0,
    val limitBlocked: Boolean = false,
    val limitUnlockedForDay: String? = null,
    val currentDayKey: String = screenTimeDayKey(LocalDate.now()),
    val breakReminderVisible: Boolean = false,
) {
    val hasPin: Boolean get() = pinHash.isNotEmpty()
    val isUnlockedToday: Boolean get() = limitUnlockedForDay == currentDayKey
}

@HiltViewModel
class TokScreenTimeViewModel @Inject constructor(
    private val settingsStore: SettingsStore,
) : ViewModel() {

    private val screenTime = ScreenTime()
    private val _state = MutableStateFlow(TokScreenTimeUiState())
    val state: StateFlow<TokScreenTimeUiState> = _state.asStateFlow()

    private var lastPersistedMin: Int = -1
    private var lastPersistedDay: String = ""

    init {
        viewModelScope.launch {
            val today = LocalDate.now()
            val todayKey = screenTimeDayKey(today)
            val storedMin = settingsStore.tokMinutes(todayKey)
            screenTime.restore(today, storedMin * 60_000L)
            lastPersistedMin = storedMin
            lastPersistedDay = todayKey

            combine(
                settingsStore.tokDailyLimitMin,
                settingsStore.tokBreakEveryMin,
                settingsStore.tokLimitPinHash,
            ) { daily, breakEvery, pinHash ->
                Triple(daily, breakEvery, pinHash)
            }.collect { (daily, breakEvery, pinHash) ->
                screenTime.dailyLimitMin = daily
                screenTime.breakEveryMin = breakEvery
                _state.update { current ->
                    val dayKey = screenTime.dayKey()
                    current.copy(
                        dailyLimitMin = daily,
                        breakEveryMin = breakEvery,
                        pinHash = pinHash,
                        usedTodayMin = screenTime.usedTodayMinutes,
                        currentDayKey = dayKey,
                        limitBlocked = screenTime.shouldBlock(daily),
                        limitUnlockedForDay = if (current.limitUnlockedForDay == dayKey) {
                            current.limitUnlockedForDay
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }

    /** Records active Tok viewing time; persists to DataStore whenever the minute count changes. */
    fun addActiveUsage(deltaMs: Long) {
        if (deltaMs <= 0L) return
        val remind = screenTime.addUsage(deltaMs)
        val usedMin = screenTime.usedTodayMinutes
        val dayKey = screenTime.dayKey()
        val sessionMin = (screenTime.sessionMs / 60_000L).toInt().coerceAtLeast(1)
        val blocked = screenTime.shouldBlock()

        _state.update { current ->
            current.copy(
                usedTodayMin = usedMin,
                sessionMin = sessionMin,
                currentDayKey = dayKey,
                limitBlocked = blocked,
                limitUnlockedForDay = if (current.limitUnlockedForDay == dayKey) {
                    current.limitUnlockedForDay
                } else {
                    null
                },
                breakReminderVisible = current.breakReminderVisible || remind,
            )
        }

        if (usedMin != lastPersistedMin || dayKey != lastPersistedDay) {
            lastPersistedMin = usedMin
            lastPersistedDay = dayKey
            viewModelScope.launch {
                settingsStore.setTokMinutes(dayKey, usedMin)
            }
        }
    }

    fun dismissBreakReminder() {
        _state.update { it.copy(breakReminderVisible = false) }
    }

    fun unlockTodayWithPin(pin: String): Boolean {
        val current = _state.value
        if (!checkScreenTimePin(pin, current.pinHash)) return false
        _state.update { it.copy(limitUnlockedForDay = it.currentDayKey) }
        return true
    }

    fun unlockTodayWithoutPin() {
        if (_state.value.hasPin) return
        _state.update { it.copy(limitUnlockedForDay = it.currentDayKey) }
    }

    fun setDailyLimit(minutes: Int) {
        viewModelScope.launch {
            settingsStore.setTokDailyLimitMin(minutes)
        }
    }

    fun setBreakEvery(minutes: Int) {
        viewModelScope.launch {
            settingsStore.setTokBreakEveryMin(minutes)
        }
    }

    fun setPin(pin: String): Boolean {
        if (!isValidScreenTimePin(pin)) return false
        viewModelScope.launch {
            settingsStore.setTokLimitPinHash(hashScreenTimePin(pin))
        }
        return true
    }

    fun clearPin() {
        viewModelScope.launch {
            settingsStore.setTokLimitPinHash("")
        }
    }

    fun verifyPin(pin: String): Boolean =
        checkScreenTimePin(pin, _state.value.pinHash)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TokScreenTimeSettingsScreen(
    onBack: () -> Unit,
) {
    val viewModel: TokScreenTimeViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()

    var showCreatePinDialog by remember { mutableStateOf(false) }
    var pendingPinAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val runGuarded: (() -> Unit) -> Unit = { action ->
        if (state.hasPin) {
            pendingPinAction = action
        } else {
            action()
        }
    }

    Scaffold(
        containerColor = WellbeingBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = WellbeingBg,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                ),
                title = {
                    Text(
                        text = stringResource(R.string.tok_screen_time_title),
                        fontWeight = FontWeight.Bold,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.tok_studio_close),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Today's summary card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(WellbeingSheet)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.tok_screen_time_today),
                    color = WellbeingMuted,
                    fontSize = 13.sp,
                )
                Text(
                    text = if (state.dailyLimitMin > 0) {
                        stringResource(R.string.tok_screen_time_minutes_of, state.usedTodayMin, state.dailyLimitMin)
                    } else {
                        stringResource(R.string.tok_screen_time_minutes, state.usedTodayMin)
                    },
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (state.dailyLimitMin > 0) {
                    val progress = (state.usedTodayMin.toFloat() / state.dailyLimitMin.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        color = if (progress >= 1f) WellbeingRed else WellbeingCyan,
                        trackColor = Color.White.copy(alpha = 0.14f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                    )
                }
            }

            // Daily limit section (Off + 40/60/90/120 min)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(WellbeingSheet)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.tok_screen_time_daily_limit),
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.tok_screen_time_daily_limit_desc),
                    color = WellbeingMuted,
                    fontSize = 12.sp,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val options = listOf(0) + TOK_DAILY_LIMITS_MIN
                    options.forEach { mins ->
                        OptionPill(
                            label = if (mins == 0) {
                                stringResource(R.string.tok_studio_off)
                            } else {
                                stringResource(R.string.tok_screen_time_minutes, mins)
                            },
                            selected = state.dailyLimitMin == mins,
                            accent = WellbeingRed,
                            onClick = {
                                if (mins != state.dailyLimitMin) {
                                    runGuarded { viewModel.setDailyLimit(mins) }
                                }
                            },
                        )
                    }
                }
            }

            // PIN section
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(WellbeingSheet)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = if (state.hasPin) WellbeingCyan else WellbeingMuted,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.tok_screen_time_pin_section),
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = stringResource(
                        if (state.hasPin) R.string.tok_screen_time_pin_active else R.string.tok_screen_time_pin_inactive
                    ),
                    color = WellbeingMuted,
                    fontSize = 12.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { runGuarded { showCreatePinDialog = true } },
                        colors = ButtonDefaults.buttonColors(containerColor = WellbeingRed),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (state.hasPin) R.string.tok_screen_time_pin_change else R.string.tok_screen_time_pin_set
                            ),
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (state.hasPin) {
                        OutlinedButton(
                            onClick = { runGuarded { viewModel.clearPin() } },
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.tok_screen_time_pin_remove),
                                color = Color.White,
                            )
                        }
                    }
                }
            }

            // Break reminder section (Off + 10/20/30 min)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(WellbeingSheet)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.tok_screen_time_break),
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.tok_screen_time_break_desc),
                    color = WellbeingMuted,
                    fontSize = 12.sp,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val options = listOf(0) + TOK_BREAK_REMINDERS_MIN
                    options.forEach { mins ->
                        OptionPill(
                            label = if (mins == 0) {
                                stringResource(R.string.tok_studio_off)
                            } else {
                                stringResource(R.string.tok_screen_time_every_min, mins)
                            },
                            selected = state.breakEveryMin == mins,
                            accent = WellbeingCyan,
                            onClick = { viewModel.setBreakEvery(mins) },
                        )
                    }
                }
            }
        }
    }

    if (showCreatePinDialog) {
        CreatePinDialog(
            onDismiss = { showCreatePinDialog = false },
            onConfirm = { pin ->
                if (viewModel.setPin(pin)) {
                    showCreatePinDialog = false
                }
            },
        )
    }

    val verifyAction = pendingPinAction
    if (verifyAction != null) {
        VerifyPinDialog(
            onDismiss = { pendingPinAction = null },
            onVerify = { pin ->
                val ok = viewModel.verifyPin(pin)
                if (ok) {
                    pendingPinAction = null
                    verifyAction()
                }
                ok
            },
        )
    }
}

@Composable
fun TokScreenTimeGate(
    active: Boolean,
    content: @Composable () -> Unit,
) {
    val viewModel: TokScreenTimeViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    var isResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val verdict = evaluateScreenTimeGate(
        active = active,
        limitBlocked = state.limitBlocked,
        limitUnlocked = state.isUnlockedToday,
        breakDue = state.breakReminderVisible,
    )

    // Count minutes ONLY while active, resumed, and not already blocked on the lock screen.
    LaunchedEffect(active, isResumed, verdict) {
        if (!active || !isResumed || verdict == ScreenTimeGateVerdict.DailyLimitBlocked) return@LaunchedEffect
        while (isActive) {
            delay(TICK_INTERVAL_MS)
            viewModel.addActiveUsage(TICK_INTERVAL_MS)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        content()

        if (verdict == ScreenTimeGateVerdict.DailyLimitBlocked) {
            DailyLimitOverlay(
                usedMin = state.usedTodayMin,
                limitMin = state.dailyLimitMin,
                hasPin = state.hasPin,
                onUnlockWithPin = viewModel::unlockTodayWithPin,
                onContinueWithoutPin = viewModel::unlockTodayWithoutPin,
            )
        }
    }

    if (verdict == ScreenTimeGateVerdict.BreakReminder) {
        AlertDialog(
            onDismissRequest = viewModel::dismissBreakReminder,
            containerColor = WellbeingSheet,
            title = {
                Text(
                    text = stringResource(R.string.tok_screen_time_break_title),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.tok_screen_time_break_body, state.sessionMin.coerceAtLeast(1)),
                    color = WellbeingMuted,
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::dismissBreakReminder) {
                    Text(
                        text = stringResource(R.string.tok_screen_time_break_continue),
                        color = WellbeingCyan,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
        )
    }
}

@Composable
private fun DailyLimitOverlay(
    usedMin: Int,
    limitMin: Int,
    hasPin: Boolean,
    onUnlockWithPin: (String) -> Boolean,
    onContinueWithoutPin: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var wrongPin by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(WellbeingBg.copy(alpha = 0.96f))
            // Consume all pointer input so underlying feed cannot be scrolled or tapped.
            .clickable(enabled = false, onClick = {})
            .padding(28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(WellbeingSheet)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(WellbeingRed.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.HourglassBottom,
                    contentDescription = null,
                    tint = WellbeingRed,
                    modifier = Modifier.size(32.dp),
                )
            }

            Text(
                text = stringResource(R.string.tok_screen_time_gate_title),
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )

            Text(
                text = stringResource(R.string.tok_screen_time_gate_body, usedMin, limitMin),
                color = WellbeingMuted,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
            )

            if (hasPin) {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { input ->
                        pin = input.filter { it in '0'..'9' }.take(PIN_LENGTH)
                        wrongPin = false
                    },
                    singleLine = true,
                    label = { Text(stringResource(R.string.tok_screen_time_pin_label), color = WellbeingMuted) },
                    isError = wrongPin,
                    supportingText = if (wrongPin) {
                        { Text(stringResource(R.string.tok_screen_time_pin_wrong), color = WellbeingRed) }
                    } else {
                        null
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = WellbeingRed,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Button(
                    onClick = {
                        if (!onUnlockWithPin(pin)) {
                            wrongPin = true
                            pin = ""
                        }
                    },
                    enabled = isValidScreenTimePin(pin),
                    colors = ButtonDefaults.buttonColors(containerColor = WellbeingRed),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.tok_screen_time_gate_unlock),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                }
            } else {
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = onContinueWithoutPin,
                    colors = ButtonDefaults.buttonColors(containerColor = WellbeingRed),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.tok_screen_time_gate_continue),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun OptionPill(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) accent.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.06f))
            .border(
                width = 1.dp,
                color = if (selected) accent else Color.White.copy(alpha = 0.14f),
                shape = RoundedCornerShape(20.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            color = if (selected) accent else Color.White,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

@Composable
private fun CreatePinDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = WellbeingSheet,
        title = { Text(stringResource(R.string.tok_screen_time_pin_create_title), color = Color.White) },
        text = {
            OutlinedTextField(
                value = pin,
                onValueChange = { input ->
                    pin = input.filter { it in '0'..'9' }.take(PIN_LENGTH)
                    invalid = false
                },
                singleLine = true,
                label = { Text(stringResource(R.string.tok_screen_time_pin_label), color = WellbeingMuted) },
                isError = invalid,
                supportingText = if (invalid) {
                    { Text(stringResource(R.string.tok_screen_time_pin_invalid), color = WellbeingRed) }
                } else {
                    null
                },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = WellbeingRed,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (isValidScreenTimePin(pin)) onConfirm(pin) else invalid = true
                },
            ) {
                Text(stringResource(R.string.tok_studio_done), color = WellbeingRed, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.tok_studio_cancel), color = WellbeingMuted)
            }
        },
    )
}

@Composable
private fun VerifyPinDialog(
    onDismiss: () -> Unit,
    onVerify: (String) -> Boolean,
) {
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = WellbeingSheet,
        title = { Text(stringResource(R.string.tok_screen_time_pin_verify_title), color = Color.White) },
        text = {
            OutlinedTextField(
                value = pin,
                onValueChange = { input ->
                    pin = input.filter { it in '0'..'9' }.take(PIN_LENGTH)
                    wrong = false
                },
                singleLine = true,
                label = { Text(stringResource(R.string.tok_screen_time_pin_label), color = WellbeingMuted) },
                isError = wrong,
                supportingText = if (wrong) {
                    { Text(stringResource(R.string.tok_screen_time_pin_wrong), color = WellbeingRed) }
                } else {
                    null
                },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = WellbeingRed,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (!onVerify(pin)) {
                        wrong = true
                        pin = ""
                    }
                },
                enabled = isValidScreenTimePin(pin),
            ) {
                Text(stringResource(R.string.tok_studio_done), color = WellbeingRed, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.tok_studio_cancel), color = WellbeingMuted)
            }
        },
    )
}
