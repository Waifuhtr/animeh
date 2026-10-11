package com.animeh.app.data.repository

import android.os.Build
import com.animeh.app.core.AppError
import com.animeh.app.core.AccountGate
import com.animeh.app.core.AppResult
import com.animeh.app.data.local.LocalAccountData
import com.animeh.app.data.local.SnapshotCache
import com.animeh.app.data.prefs.AuthState
import com.animeh.app.data.prefs.SessionStore
import com.animeh.app.data.prefs.SettingsStore
import com.animeh.app.data.prefs.isAdmin
import com.animeh.app.data.prefs.user
import com.animeh.app.data.remote.ApiErrorMapper
import com.animeh.app.data.remote.PublicApi
import com.animeh.app.data.remote.UserApi
import com.animeh.app.data.remote.dto.*
import kotlinx.coroutines.flow.StateFlow
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Signing in, signing out, and who is signed in.
 *
 * Sign-out clears the local database as well as the token. Leaving one user's
 * watch history in the cache for the next person to sign in on the same phone
 * is a privacy bug that only shows up when a device is shared.
 */
@Singleton
class AuthRepository @Inject constructor(
    private val publicApi: PublicApi,
    private val userApi: UserApi,
    private val sessionStore: SessionStore,
    private val settingsStore: SettingsStore,
    private val localData: LocalAccountData,
    private val snapshotCache: SnapshotCache,
    private val achievements: javax.inject.Provider<com.animeh.app.domain.AchievementCenter>,
) {

    val authState: StateFlow<AuthState> = sessionStore.state

    val currentUser: UserDto? get() = sessionStore.state.value.user

    val isSignedIn: Boolean get() = sessionStore.state.value is AuthState.SignedIn

    /** The signed-in account's id, or null when nobody is. */
    val currentUserId: Long? get() = sessionStore.state.value.user?.id

    /** Whether the app should draw admin UI. The server decides what it does. */
    val isAdmin: Boolean get() = sessionStore.state.value.isAdmin

    suspend fun login(login: String, password: String): AppResult<UserDto> =
        ApiErrorMapper.call({ it }) {
            publicApi.login(LoginRequest(login.trim(), password, deviceLabel()))
        }.also { result ->
            if (result is AppResult.Success) startSession(result.data)
        }.let { result ->
            when (result) {
                is AppResult.Success -> AppResult.Success(result.data.user)
                is AppResult.Failure -> result
            }
        }

    suspend fun register(username: String, email: String, password: String): AppResult<UserDto> {
        // Checked before the request so the user is told immediately rather
        // than after a round trip; the server checks it again regardless.
        if (password.length < MIN_PASSWORD_LENGTH) {
            return AppResult.Failure(AppError.Message("Şifre en az 8 karakter olmalı."))
        }

        val result = ApiErrorMapper.call({ it }) {
            publicApi.register(RegisterRequest(username.trim(), email.trim(), password, deviceLabel()))
        }

        if (result is AppResult.Success) startSession(result.data)

        return when (result) {
            is AppResult.Success -> AppResult.Success(result.data.user)
            is AppResult.Failure -> result
        }
    }

    suspend fun forgotPassword(login: String): AppResult<Unit> =
        ApiErrorMapper.call({ Unit }) { publicApi.forgotPassword(ForgotPasswordRequest(login.trim())) }

    suspend fun changePassword(current: String, new: String): AppResult<Unit> {
        if (new.length < MIN_PASSWORD_LENGTH) {
            return AppResult.Failure(AppError.Message("Yeni şifre en az 8 karakter olmalı."))
        }

        val result = ApiErrorMapper.call({ it }) {
            userApi.changePassword(ChangePasswordRequest(current, new))
        }

        // The server rotates every session on a password change and hands back
        // a fresh pair for this device; saving it is what keeps the user from
        // being signed out by their own action.
        if (result is AppResult.Success) sessionStore.save(result.data)

        return when (result) {
            is AppResult.Success -> AppResult.Success(Unit)
            is AppResult.Failure -> result
        }
    }

    /**
     * Sign out.
     *
     * The local state is cleared whatever the server says. If the network call
     * fails the token stays valid server-side until it expires, but leaving the
     * user apparently signed in on a device they just signed out of is worse.
     */
    suspend fun logout(): AppResult<Unit> {
        val result = ApiErrorMapper.call({ Unit }) { userApi.logout() }

        sessionStore.clear()
        clearLocalData()

        // Signing out is the way off the suspension screen: whoever signs in
        // next is a different account, and it must not still be blocked.
        AccountGate.clear()

        return AppResult.Success(Unit).takeIf { result is AppResult.Success } ?: AppResult.Success(Unit)
    }

    /**
     * Re-read what this account is allowed to do.
     *
     * Deliberately not [refreshProfile]: that one also applies the server's
     * settings over the local ones, which is right on a fresh sign-in and
     * wrong on every launch — it would quietly undo a preference changed on
     * this device. This asks the same endpoint and keeps only the roles.
     */
    suspend fun refreshRoles(): AppResult<UserDto> =
        ApiErrorMapper.call({ it.user }) { userApi.profile() }
            .also { result ->
                if (result is AppResult.Success) sessionStore.updateUser(result.data)
            }

    /**
     * The stored profile, with nothing asked of the network.
     *
     * Exists so the profile screen can draw itself the instant it opens,
     * exactly like `CatalogRepository.cachedHome` does for the home screen.
     */
    suspend fun cachedProfile(): ProfileDto? = snapshotCache.read(PROFILE_KEY)

    suspend fun refreshProfile(): AppResult<ProfileDto> =
        ApiErrorMapper.call({ it }) { userApi.profile() }
            .also { result ->
                if (result is AppResult.Success) {
                    sessionStore.updateUser(result.data.user)
                    // A badge earned since the last look gets its card.
                    achievements.get().onStats(result.data.user.id, result.data.stats)
                    // The server's copy wins on a fresh sign-in, so preferences
                    // follow the account to a new device.
                    settingsStore.applyRemote(result.data.settings)
                    snapshotCache.write(PROFILE_KEY, result.data)
                }
            }

    /**
     * Replace the profile picture.
     *
     * The saved user is updated from the response rather than refetched: the
     * server has just told us the new address, and the avatar on screen should
     * change with the upload, not with the next profile load.
     */
    suspend fun uploadAvatar(bytes: ByteArray): AppResult<String> =
        ApiErrorMapper.call({ it }) {
            userApi.uploadAvatar(bytes.toRequestBody(IMAGE_MEDIA_TYPE))
        }.also { result ->
            if (result is AppResult.Success) {
                result.data.user?.let { sessionStore.updateUser(it) }
            }
        }.let { result ->
            when (result) {
                is AppResult.Success -> AppResult.Success(result.data.avatar)
                is AppResult.Failure -> result
            }
        }

    suspend fun updateProfile(displayName: String?, email: String?): AppResult<UserDto> =
        ApiErrorMapper.call({ it.user }) {
            userApi.updateProfile(UpdateProfileRequest(displayName, email))
        }.also { result ->
            if (result is AppResult.Success) sessionStore.updateUser(result.data)
        }

    private suspend fun clearLocalData() {
        // Watch history and library belong to the account that was signed in;
        // the next person on this device must not inherit them. Snapshots join
        // them for the same reason — a wallet balance or a profile's stats are
        // exactly as personal, and leaving them means the next person on this
        // device sees the previous one's numbers for however long it takes the
        // next network call to overwrite them.
        localData.wipe()
    }

    /**
     * Keep a new session, after making sure the local rows are this
     * account's. A different account than the one whose history is on the
     * device wipes it first — see [LocalAccountData].
     */
    private suspend fun startSession(session: SessionDto) {
        localData.claimFor(session.user.id)
        sessionStore.save(session)
    }

    /** A human-readable device name for the sessions list. */
    private fun deviceLabel(): String =
        listOf(Build.MANUFACTURER, Build.MODEL)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .take(80)
            .ifBlank { "Android" }

    private companion object {
        const val MIN_PASSWORD_LENGTH = 8

        /** Where the own profile snapshot lives; one row, one account at a time. */
        const val PROFILE_KEY = "profile:me"

        /**
         * The server decides the real type from the bytes, so this is only what
         * the request declares; a generic image type keeps it from claiming a
         * format the file is not.
         */
        val IMAGE_MEDIA_TYPE = "application/octet-stream".toMediaType()
    }
}
