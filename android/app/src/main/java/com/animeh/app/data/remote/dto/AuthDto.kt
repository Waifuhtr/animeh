package com.animeh.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SessionDto(
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("refresh_token") val refreshToken: String = "",
    @SerialName("token_type") val tokenType: String = "Bearer",
    @SerialName("expires_in") val expiresIn: Long = 0,
    @SerialName("refresh_expires_in") val refreshExpiresIn: Long = 0,
    val user: UserDto = UserDto(),
)

@Serializable
data class UserDto(
    val id: Long = 0,
    val username: String = "",
    @SerialName("display_name") val displayName: String = "",
    val email: String = "",
    val avatar: String = "",
    val roles: List<String> = emptyList(),
    /** False only while a changed or new address waits for its code. */
    @SerialName("email_verified") @Serializable(with = LenientBoolean::class) val emailVerified: Boolean = true,
    /**
     * Draws the admin tab and nothing else.
     *
     * §8: the server re-checks the capability on every admin endpoint, so a
     * client that forges this reaches the same 403 as anyone else.
     */
    @SerialName("is_admin") @Serializable(with = LenientBoolean::class) val isAdmin: Boolean = false,
    /** Draws the smaller panel: the catalog, the report queue, suspensions. */
    @SerialName("is_moderator") @Serializable(with = LenientBoolean::class) val isModerator: Boolean = false,
    /** Non-null while a suspension or ban is in force. */
    val ban: BanDto? = null,
    val registered: String = "",
    val stats: UserStatsDto? = null,
    /**
     * The frame this person is wearing, if any.
     *
     * On the user rather than fetched per screen, because every place a user
     * is drawn — a friends list, a room, the standings — is a place they
     * should be drawn wearing what they chose.
     */
    val frame: FrameDto? = null,
    /** A slug from the palette, never a colour value. */
    val theme: String = "shu",
)

@Serializable
data class UserStatsDto(
    @SerialName("episodes_started") val episodesStarted: Int = 0,
    @SerialName("episodes_completed") val episodesCompleted: Int = 0,
    @SerialName("seconds_watched") val secondsWatched: Long = 0,
    @SerialName("works_started") val worksStarted: Int = 0,
    /** Series where every published episode has been watched through. */
    @SerialName("works_completed") val worksCompleted: Int = 0,
    val favorites: Int = 0,
    /**
     * Reading, counted apart from watching.
     *
     * A chapter is an episode row and a page counts as a second, so without
     * this split every number above was quietly including manga — the profile
     * said somebody had watched two hours of anime when they had read a
     * doujinshi.
     */
    val manga: MangaStatsDto = MangaStatsDto(),
    /** And novels, whose "seconds" are reading time. */
    val novel: NovelStatsDto = NovelStatsDto(),
)

@Serializable
data class NovelStatsDto(
    @SerialName("chapters_started") val chaptersStarted: Int = 0,
    @SerialName("chapters_completed") val chaptersCompleted: Int = 0,
    @SerialName("seconds_read") val secondsRead: Long = 0,
    @SerialName("works_started") val worksStarted: Int = 0,
    @SerialName("works_completed") val worksCompleted: Int = 0,
) {
    val any: Boolean get() = chaptersStarted > 0
}

@Serializable
data class MangaStatsDto(
    @SerialName("chapters_started") val chaptersStarted: Int = 0,
    @SerialName("chapters_completed") val chaptersCompleted: Int = 0,
    @SerialName("pages_read") val pagesRead: Long = 0,
    @SerialName("works_started") val worksStarted: Int = 0,
    @SerialName("works_completed") val worksCompleted: Int = 0,
) {
    /** Whether there is anything worth drawing a card for. */
    val any: Boolean get() = chaptersStarted > 0 || pagesRead > 0
}

@Serializable
data class ProfileDto(
    val user: UserDto = UserDto(),
    val stats: UserStatsDto = UserStatsDto(),
    val settings: AppSettingsDto = AppSettingsDto(),
    val points: WalletDto = WalletDto(),
)

@Serializable
data class AppSettingsDto(
    val theme: String = "dark",
    val language: String = "tr",
    @SerialName("default_quality") val defaultQuality: String = "auto",
    @SerialName("subtitle_language") val subtitleLanguage: String = "tr",
    @SerialName("subtitles_enabled") @Serializable(with = LenientBoolean::class) val subtitlesEnabled: Boolean = true,
    @SerialName("autoplay_next") @Serializable(with = LenientBoolean::class) val autoplayNext: Boolean = true,
    @SerialName("skip_intro") @Serializable(with = LenientBoolean::class) val skipIntro: Boolean = true,
    @SerialName("wifi_only_download") @Serializable(with = LenientBoolean::class) val wifiOnlyDownload: Boolean = true,
    @Serializable(with = LenientBoolean::class) val notifications: Boolean = true,
    @SerialName("data_saver") @Serializable(with = LenientBoolean::class) val dataSaver: Boolean = false,
)

@Serializable
data class SettingsEnvelopeDto(val settings: AppSettingsDto = AppSettingsDto())

@Serializable
data class UserEnvelopeDto(val user: UserDto = UserDto())

@Serializable
data class LoginRequest(
    val login: String,
    val password: String,
    val device: String = "",
)

@Serializable
data class RegisterRequest(
    val username: String,
    val email: String,
    val password: String,
    val device: String = "",
)

/**
 * What `/auth/register` answers.
 *
 * Either a session (verification off, or an exempt account) or the
 * verification fields, never both — one class because the endpoint is one.
 */
@Serializable
data class RegisterResultDto(
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("refresh_token") val refreshToken: String = "",
    @SerialName("token_type") val tokenType: String = "Bearer",
    @SerialName("expires_in") val expiresIn: Long = 0,
    @SerialName("refresh_expires_in") val refreshExpiresIn: Long = 0,
    val user: UserDto = UserDto(),
    @SerialName("verification_required") @Serializable(with = LenientBoolean::class) val verificationRequired: Boolean = false,
    val login: String = "",
    val email: String = "",
    @Serializable(with = LenientBoolean::class) val sent: Boolean = false,
    @SerialName("retry_after") val retryAfter: Int = 0,
) {
    fun session(): SessionDto = SessionDto(accessToken, refreshToken, tokenType, expiresIn, refreshExpiresIn, user)
}

/** What `/auth/verify-email/resend` answers. */
@Serializable
data class VerificationDto(
    @SerialName("verification_required") @Serializable(with = LenientBoolean::class) val verificationRequired: Boolean = false,
    val login: String = "",
    val email: String = "",
    @Serializable(with = LenientBoolean::class) val sent: Boolean = false,
    @SerialName("retry_after") val retryAfter: Int = 0,
)

@Serializable
data class VerifyEmailRequest(
    val login: String,
    val code: String,
    val device: String = "",
)

@Serializable
data class ResendCodeRequest(val login: String)

@Serializable
data class RefreshRequest(
    @SerialName("refresh_token") val refreshToken: String,
    val device: String = "",
)

@Serializable
data class ForgotPasswordRequest(val login: String)

@Serializable
data class ChangePasswordRequest(
    @SerialName("current_password") val currentPassword: String,
    @SerialName("new_password") val newPassword: String,
)

@Serializable
data class ProgressRequest(
    @SerialName("episode_id") val episodeId: Long,
    @SerialName("position_seconds") val positionSeconds: Int,
    @SerialName("duration_seconds") val durationSeconds: Int = 0,
    /**
     * Seconds actually played, which is what decides whether the episode
     * counts. The position alone cannot: dragging to the credits sets it
     * without any of the episode having been seen.
     */
    @SerialName("watched_seconds") val watchedSeconds: Int = 0,
)

@Serializable
data class UpdateProfileRequest(
    @SerialName("display_name") val displayName: String? = null,
    val email: String? = null,
)

/**
 * WordPress's error body. Every `WP_Error` a REST route returns serialises to
 * exactly this, which is why one shape covers every failure from the backend.
 */
@Serializable
data class ApiErrorDto(
    val code: String = "",
    val message: String = "",
    val data: ApiErrorDataDto? = null,
)

@Serializable
data class ApiErrorDataDto(
    val status: Int = 0,
    @SerialName("retry_after") val retryAfter: Int = 0,
    val reason: String = "",
    /** Set on an ACCOUNT_BANNED refusal: when it lifts, or empty if never. */
    @SerialName("expires_at") val expiresAt: String = "",
    @Serializable(with = LenientBoolean::class) val permanent: Boolean = false,
    /** Set on an EMAIL_UNVERIFIED refusal: the account and its masked address. */
    val login: String = "",
    val email: String = "",
    /** Set on a wrong verification code. */
    @SerialName("attempts_left") val attemptsLeft: Int = -1,
)

/**
 * A suspension or a ban, as the server describes it.
 *
 * `expiresAt` empty and [permanent] true is a ban; a timestamp is a
 * suspension that lifts itself.
 */
@Serializable
data class BanDto(
    val reason: String = "",
    @SerialName("expires_at") val expiresAt: String = "",
    @Serializable(with = LenientBoolean::class) val permanent: Boolean = true,
    @SerialName("created_at") val createdAt: String = "",
)

/** What the backend says about itself before anyone has signed in. */
@Serializable
data class ClientConfigDto(
    @SerialName("api_base") val apiBase: String = "",
    @SerialName("registration_open") @Serializable(with = LenientBoolean::class)
    val registrationOpen: Boolean = true,
    @SerialName("site_name") val siteName: String = "",
    /** Empty when the operator has not set Firebase up. */
    @Serializable(with = FirebaseConfigOrEmpty::class)
    val firebase: FirebaseConfigDto = FirebaseConfigDto(),
    /** Empty when advertising is off, which is the default. */
    @Serializable(with = AdConfigOrEmpty::class)
    val ads: AdConfigDto = AdConfigDto(),
    /** The newest app version; empty when no update is being required. */
    @Serializable(with = AppUpdateOrEmpty::class)
    val update: AppUpdateDto = AppUpdateDto(),
)

/**
 * The newest app, where to get it, what changed and how to install it.
 *
 * An app older than [latestVersion] shows a screen it cannot get past until
 * it is updated.
 */
@Serializable
data class AppUpdateDto(
    @SerialName("latest_version") val latestVersion: String = "",
    val url: String = "",
    val notes: String = "",
    val help: String = "",
) {
    val isUsable: Boolean get() = latestVersion.isNotBlank() && url.isNotBlank()
}

/**
 * An object that may arrive as `[]`.
 *
 * PHP encodes an empty array as a JSON list, and older plugins sent `"ads": []`
 * when advertising was off — which failed the whole config, so an app on such
 * a site never heard anything from it. Read as an empty object instead.
 */
open class ObjectOrEmpty<T : Any>(serializer: kotlinx.serialization.KSerializer<T>) :
    kotlinx.serialization.json.JsonTransformingSerializer<T>(serializer) {
    override fun transformDeserialize(element: kotlinx.serialization.json.JsonElement): kotlinx.serialization.json.JsonElement =
        if (element is kotlinx.serialization.json.JsonArray) kotlinx.serialization.json.JsonObject(emptyMap()) else element
}

object FirebaseConfigOrEmpty : ObjectOrEmpty<FirebaseConfigDto>(FirebaseConfigDto.serializer())
object AdConfigOrEmpty : ObjectOrEmpty<AdConfigDto>(AdConfigDto.serializer())
object AppUpdateOrEmpty : ObjectOrEmpty<AppUpdateDto>(AppUpdateDto.serializer())

/**
 * What the player is told about advertising.
 *
 * An empty [tag] means off, and off is what an app that has never been told
 * otherwise does: it asks nobody for anything. That is deliberately the same
 * shape as the Firebase config above — a server with nothing configured is a
 * feature that simply is not offered, rather than a screen full of errors.
 */
@Serializable
data class AdConfigDto(
    val tag: String = "",
    /** Seconds of playback between breaks. */
    val interval: Int = 0,
    @Serializable(with = LenientBoolean::class) val skippable: Boolean = true,
    @SerialName("skip_after") val skipAfter: Int = 5,
    @Serializable(with = LenientBoolean::class) val preroll: Boolean = false,
    /** The card shown before each break, and for how long; blank or zero for none. */
    val notice: String = "",
    @SerialName("notice_seconds") val noticeSeconds: Int = 0,
) {
    val isUsable: Boolean get() = tag.isNotBlank() && interval > 0
}
