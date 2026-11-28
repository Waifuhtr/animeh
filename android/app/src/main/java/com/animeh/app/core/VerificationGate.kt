package com.animeh.app.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * An account that has to confirm its email address before it may continue.
 *
 * @property login What the code is checked against (the username).
 * @property email The address, masked by the server ("wa••••tr@gmail.com").
 * @property retryAfterSeconds How long until another code may be asked for.
 */
data class PendingVerification(
    val login: String,
    val email: String,
    val retryAfterSeconds: Int,
)

/**
 * Whether the code screen should be showing.
 *
 * Set from two places: a sign-up the server answered with "verify first", and
 * any response refused with `EMAIL_UNVERIFIED` — which is how a sign-in with
 * the right password, and an account whose address was just changed, both end
 * up here. A singleton for the same reason [AccountGate] is: the shell that
 * draws the screen sits above the object graph that receives the refusal.
 */
object VerificationGate {

    private val _pending = MutableStateFlow<PendingVerification?>(null)

    /** Non-null while an account is waiting for its code. */
    val pending: StateFlow<PendingVerification?> = _pending.asStateFlow()

    fun require(pending: PendingVerification) {
        _pending.value = pending
    }

    fun clear() {
        _pending.value = null
    }
}
