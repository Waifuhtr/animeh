package com.animeh.app.ui.screens.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.animeh.app.R
import com.animeh.app.core.AppError
import com.animeh.app.core.AppResult
import com.animeh.app.core.PendingVerification
import com.animeh.app.core.explain
import com.animeh.app.data.repository.AuthRepository
import com.animeh.app.ui.theme.DividerSubtle
import com.animeh.app.ui.theme.StatusError
import com.animeh.app.ui.theme.SurfaceRaised
import com.animeh.app.ui.theme.TextMuted
import com.animeh.app.ui.theme.TextPrimary
import com.animeh.app.ui.theme.TextSecondary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the code screen shows. */
data class VerifyUiState(
    val submitting: Boolean = false,
    val resending: Boolean = false,
    /** Seconds until "send again" works. */
    val wait: Int = 0,
    val error: String? = null,
    val info: String? = null,
)

@HiltViewModel
class VerifyEmailViewModel @Inject constructor(
    private val repository: AuthRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(VerifyUiState())
    val state: StateFlow<VerifyUiState> = _state.asStateFlow()

    private var ticking = false

    /** Start the countdown the server asked for. */
    fun startCountdown(seconds: Int) {
        _state.update { it.copy(wait = seconds.coerceIn(0, 3600)) }
        if (ticking) return
        ticking = true
        viewModelScope.launch {
            while (_state.value.wait > 0) {
                delay(1_000)
                _state.update { it.copy(wait = (it.wait - 1).coerceAtLeast(0)) }
            }
            ticking = false
        }
    }

    fun verify(pending: PendingVerification, code: String) {
        val digits = code.filter(Char::isDigit)
        if (digits.length != CODE_LENGTH || _state.value.submitting) return

        viewModelScope.launch {
            _state.update { it.copy(submitting = true, error = null, info = null) }

            when (val result = repository.verifyEmail(pending.login, digits)) {
                // The gate closes itself on success and the screen goes away.
                is AppResult.Success -> _state.update { it.copy(submitting = false) }
                is AppResult.Failure ->
                    _state.update { it.copy(submitting = false, error = result.error.explain()) }
            }
        }
    }

    fun resend(pending: PendingVerification, sentMessage: String) {
        if (_state.value.wait > 0 || _state.value.resending) return

        viewModelScope.launch {
            _state.update { it.copy(resending = true, error = null, info = null) }

            when (val result = repository.resendCode(pending.login)) {
                is AppResult.Success -> {
                    _state.update {
                        it.copy(resending = false, info = if (result.data.sent) sentMessage else null)
                    }
                    startCountdown(result.data.retryAfter.takeIf { it > 0 } ?: 60)
                }
                is AppResult.Failure -> {
                    _state.update { it.copy(resending = false, error = result.error.explain()) }
                    (result.error as? AppError.RateLimited)?.let { startCountdown(it.retryAfterSeconds) }
                }
            }
        }
    }

    fun cancel() {
        viewModelScope.launch { repository.abandonVerification() }
    }

    private companion object {
        const val CODE_LENGTH = 6
    }
}

/**
 * The screen between "account created" and "signed in".
 *
 * Above everything, like the suspension screen, because nothing else the
 * account tries will be answered until this is done. The code field asks for
 * the numeric keyboard and submits itself on the sixth digit — the fewer taps
 * between the mail app and here, the fewer people give up.
 */
@Composable
fun EmailVerifyScreen(
    pending: PendingVerification,
    viewModel: VerifyEmailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var code by remember(pending.login) { mutableStateOf("") }
    val focus = remember { FocusRequester() }

    val sentMessage = stringResource(R.string.verify_resent)

    LaunchedEffect(pending) {
        viewModel.startCountdown(pending.retryAfterSeconds)
        focus.requestFocus()
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                Icons.Outlined.MarkEmailUnread,
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.primary,
            )

            Spacer(Modifier.height(18.dp))

            Text(
                stringResource(R.string.verify_title),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(10.dp))

            Text(
                if (pending.email.isNotBlank()) {
                    stringResource(R.string.verify_body, pending.email)
                } else {
                    stringResource(R.string.verify_body_no_email)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(24.dp))

            OutlinedTextField(
                value = code,
                onValueChange = { input ->
                    val digits = input.filter(Char::isDigit).take(6)
                    code = digits
                    if (digits.length == 6) viewModel.verify(pending, digits)
                },
                placeholder = {
                    Text(
                        "••••••",
                        color = TextMuted,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                        fontSize = 28.sp,
                    )
                },
                singleLine = true,
                textStyle = TextStyle(
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 10.sp,
                    textAlign = TextAlign.Center,
                    color = TextPrimary,
                ),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { viewModel.verify(pending, code) }),
                shape = MaterialTheme.shapes.medium,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = SurfaceRaised,
                    unfocusedContainerColor = SurfaceRaised,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = DividerSubtle,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus),
            )

            state.error?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = StatusError, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }

            state.info?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = TextSecondary, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }

            Spacer(Modifier.height(20.dp))

            AuthSubmitButton(
                text = stringResource(R.string.verify_submit),
                onClick = { viewModel.verify(pending, code) },
                enabled = code.length == 6,
                loading = state.submitting,
            )

            Spacer(Modifier.height(8.dp))

            TextButton(
                onClick = { viewModel.resend(pending, sentMessage) },
                enabled = state.wait == 0 && !state.resending,
            ) {
                Text(
                    if (state.wait > 0) stringResource(R.string.verify_resend_wait, state.wait)
                    else stringResource(R.string.verify_resend)
                )
            }

            Spacer(Modifier.height(6.dp))

            Text(
                stringResource(R.string.verify_spam_hint),
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(16.dp))

            TextButton(onClick = viewModel::cancel) {
                Text(stringResource(R.string.verify_cancel), color = TextMuted)
            }
        }
    }
}
