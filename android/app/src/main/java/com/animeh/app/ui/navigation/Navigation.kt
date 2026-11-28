package com.animeh.app.ui.navigation

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.vector.ImageVector
import com.animeh.app.R
import com.animeh.app.domain.KIND_ANIME

/**
 * Every destination, as data.
 *
 * Routes are built through the helpers rather than string-concatenated at call
 * sites, so an argument added to a route is a compile error everywhere it is
 * navigated to instead of a runtime crash on one path nobody tested.
 */
object Routes {
    const val HOME = "home"
    const val DISCOVER = "discover"
    const val LIBRARY = "library"
    const val ROOMS = "rooms"
    const val PROFILE = "profile"

    const val SETTINGS = "settings"
    const val LOGIN = "login"
    const val REGISTER = "register"
    const val FORGOT_PASSWORD = "forgot_password"
    const val CHANGE_PASSWORD = "change_password"

    private const val DETAIL_BASE = "detail"
    const val DETAIL = "$DETAIL_BASE/{workId}"
    fun detail(workId: Long) = "$DETAIL_BASE/$workId"

    // Browsing and filtering live on the Discover tab, which is a top-level
    // destination. There was a `search?query=…&genre=…` route here that no
    // NavHost entry ever registered, so navigating to it threw rather than
    // opening anything.

    // Admin.
    const val ADMIN = "admin"
    const val ADMIN_WORKS = "admin/works"
    const val ADMIN_TENRAI = "admin/tenrai"
    const val ADMIN_USERS = "admin/users"
    const val ADMIN_ANNOUNCEMENTS = "admin/announcements"
    const val ADMIN_LOGS = "admin/logs"
    const val ADMIN_FONTS = "admin/fonts"
    const val ADMIN_TERMS = "admin/terms"
    const val FRIENDS = "friends"
    const val ROOM = "room"
    const val FRAME_SHOP = "frames"

    private const val READER_BASE = "read"
    const val READER = "$READER_BASE/{chapterId}"
    fun reader(chapterId: Long) = "$READER_BASE/$chapterId"

    /** The novel reader: text rather than pages. */
    private const val NOVEL_READER_BASE = "novel"
    const val NOVEL_READER = "$NOVEL_READER_BASE/{chapterId}"
    fun novelReader(chapterId: Long) = "$NOVEL_READER_BASE/$chapterId"
    const val LEADERBOARD = "leaderboard"

    /* ── AnimehTok ───────────────────────────────────────────────────── */

    /** The swipe feed. Not a bottom-bar tab: it is a mode, entered from Home. */
    const val SHORTS = "shorts"
    const val SHORTS_UPLOAD = "shorts/upload"
    const val SHORTS_SEARCH = "shorts/search"
    const val SHORTS_NOTIFICATIONS = "shorts/notifications"
    const val SHORTS_PROFILE = "shorts/profile"
    const val SHORTS_EXPLORE = "shorts/explore"

    /** Upload with a video the studio already produced. */
    private const val SHORTS_UPLOAD_WITH_BASE = "shorts/upload-with"
    const val SHORTS_UPLOAD_WITH = "$SHORTS_UPLOAD_WITH_BASE?uri={uri}&sound={sound}&stitch={stitch}"
    fun shortsUploadWith(uri: String, soundId: Long = 0L, stitchOf: Long = 0L) =
        "$SHORTS_UPLOAD_WITH_BASE?uri=" + Uri.encode(uri) + "&sound=$soundId&stitch=$stitchOf"

    /** The studio: camera → editor → upload. */
    private const val TOK_CAMERA_BASE = "shorts/camera"
    const val TOK_CAMERA_ROUTE = "$TOK_CAMERA_BASE?sound={sound}"
    const val TOK_CAMERA = TOK_CAMERA_BASE
    fun tokCamera(soundId: Long) = "$TOK_CAMERA_BASE?sound=$soundId"

    private const val TOK_EDITOR_BASE = "shorts/editor"
    const val TOK_EDITOR = "$TOK_EDITOR_BASE?uri={uri}&draft={draft}&sound={sound}&stitch={stitch}"
    fun tokEditor(uri: String, draftId: Long = 0L, soundId: Long = 0L, stitchOf: Long = 0L) =
        "$TOK_EDITOR_BASE?uri=" + Uri.encode(uri) + "&draft=$draftId&sound=$soundId&stitch=$stitchOf"

    private const val TOK_STITCH_BASE = "shorts/stitch"
    const val TOK_STITCH = "$TOK_STITCH_BASE/{sourceId}"
    fun tokStitch(sourceId: Long) = "$TOK_STITCH_BASE/$sourceId"

    /** One video by slug (a /tok/ link), with nothing else around it. */
    private const val SHORTS_SINGLE_BASE = "shorts/v"
    const val SHORTS_SINGLE = "$SHORTS_SINGLE_BASE/{slug}"
    fun shortsSingle(slug: String) = "$SHORTS_SINGLE_BASE/" + Uri.encode(slug)

    /** A grid's videos as a feed; the list itself travels in TokFeedHandoff. */
    const val SHORTS_LIST = "shorts/list?mode={mode}"
    const val SHORTS_LIST_OPEN = "shorts/list?mode=list"

    /** One video by id (a notification, a tag or sound grid). */
    private const val SHORTS_BY_ID_BASE = "shorts/i"
    const val SHORTS_BY_ID = "$SHORTS_BY_ID_BASE/{shortId}"
    fun shortsById(id: Long) = "$SHORTS_BY_ID_BASE/$id"

    private const val TOK_COLLECTION_BASE = "shorts/collection"
    const val TOK_COLLECTION = "$TOK_COLLECTION_BASE/{collectionId}"
    fun tokCollection(id: Long) = "$TOK_COLLECTION_BASE/$id"

    private const val TOK_PLAYLIST_BASE = "shorts/playlist"
    const val TOK_PLAYLIST = "$TOK_PLAYLIST_BASE/{playlistId}"
    fun tokPlaylist(id: Long) = "$TOK_PLAYLIST_BASE/$id"

    const val TOK_HISTORY = "shorts/history"
    const val TOK_SETTINGS = "shorts/settings"
    const val TOK_BLOCKED = "shorts/blocked"
    const val TOK_KEYWORDS = "shorts/keywords"

    const val TOK_DRAFTS = "shorts/drafts"
    const val TOK_SCREEN_TIME = "shorts/screen-time"

    private const val SHORTS_TAG_BASE = "shorts/tag"
    const val SHORTS_TAG = "$SHORTS_TAG_BASE/{tag}"

    /**
     * A tag page.
     *
     * The tag is encoded because it is somebody's typed text: "#c++" and
     * "#kedi/köpek" are both legal tags and both break a route that pastes
     * them in raw.
     */
    fun shortsTag(tag: String) = "$SHORTS_TAG_BASE/" + Uri.encode(tag)

    private const val SHORTS_SOUND_BASE = "shorts/sound"
    const val SHORTS_SOUND = "$SHORTS_SOUND_BASE/{soundId}"
    fun shortsSound(soundId: Long) = "$SHORTS_SOUND_BASE/$soundId"

    private const val SHORTS_CREATOR_BASE = "shorts/user"
    const val SHORTS_CREATOR = "$SHORTS_CREATOR_BASE/{creatorId}"
    fun shortsCreator(creatorId: Long) = "$SHORTS_CREATOR_BASE/$creatorId"

    private const val PROFILE_BASE = "profile/user"
    const val PUBLIC_PROFILE = "$PROFILE_BASE/{userId}"
    fun publicProfile(userId: Long) = "$PROFILE_BASE/$userId"

    const val ADMIN_TMDB = "admin/tmdb"
    const val ADMIN_REPORTS = "admin/reports"
    const val ADMIN_MODERATORS = "admin/moderators"
    const val ADMIN_SERVER = "admin/server"
    const val ADMIN_FRAMES = "admin/frames"
    const val ADMIN_EMOJIS = "admin/emojis"
    const val SCHEDULE = "schedule"
    const val RECAP = "recap"
    const val ADMIN_MANGA = "admin/manga"
    const val ADMIN_SHORTS = "admin/shorts"

    private const val ADMIN_WORK_BASE = "admin/work"
    const val ADMIN_WORK_EDIT = "$ADMIN_WORK_BASE/{workId}?kind={kind}"

    /**
     * The edit form, told which shelf it is on.
     *
     * A new work needs it: without a kind every one created here is an anime,
     * which is why a manga could not be added from the panel at all. An
     * existing work ignores it and uses its own.
     */
    fun adminWork(workId: Long, kind: String = KIND_ANIME) =
        "$ADMIN_WORK_BASE/$workId?kind=$kind"

    private const val ADMIN_EPISODES_BASE = "admin/episodes"
    const val ADMIN_EPISODES = "$ADMIN_EPISODES_BASE/{workId}"
    fun adminEpisodes(workId: Long) = "$ADMIN_EPISODES_BASE/$workId"

    private const val ADMIN_EPISODE_BASE = "admin/episode"
    const val ADMIN_EPISODE_EDIT = "$ADMIN_EPISODE_BASE/{workId}/{episodeId}"
    fun adminEpisode(workId: Long, episodeId: Long) = "$ADMIN_EPISODE_BASE/$workId/$episodeId"

    /** The manga shelf: the same list as anime, asked for the other kind. */
    const val ADMIN_MANGA_LIBRARY = "admin/manga/library"

    private const val ADMIN_CHAPTERS_BASE = "admin/manga/chapters"
    const val ADMIN_CHAPTERS = "$ADMIN_CHAPTERS_BASE/{workId}"
    fun adminChapters(workId: Long) = "$ADMIN_CHAPTERS_BASE/$workId"

    private const val ADMIN_PAGES_BASE = "admin/manga/pages"
    const val ADMIN_CHAPTER_PAGES = "$ADMIN_PAGES_BASE/{chapterId}"
    fun adminChapterPages(chapterId: Long) = "$ADMIN_PAGES_BASE/$chapterId"

    /* ── Novels ───────────────────────────────────────────────────── */

    /** The novel shelf: the same list as anime and manga, asked for novels. */
    const val ADMIN_NOVEL_LIBRARY = "admin/novel/library"

    private const val ADMIN_NOVEL_CHAPTERS_BASE = "admin/novel/chapters"
    const val ADMIN_NOVEL_CHAPTERS = "$ADMIN_NOVEL_CHAPTERS_BASE/{workId}"
    fun adminNovelChapters(workId: Long) = "$ADMIN_NOVEL_CHAPTERS_BASE/$workId"

    /** The chapter editor. Chapter 0 is a new chapter. */
    private const val ADMIN_NOVEL_EDITOR_BASE = "admin/novel/editor"
    const val ADMIN_NOVEL_EDITOR = "$ADMIN_NOVEL_EDITOR_BASE/{workId}/{chapterId}"
    fun adminNovelEditor(workId: Long, chapterId: Long) = "$ADMIN_NOVEL_EDITOR_BASE/$workId/$chapterId"

    /** Importing a book — EPUB, PDF or text — into one novel. */
    private const val ADMIN_NOVEL_IMPORT_BASE = "admin/novel/import"
    const val ADMIN_NOVEL_IMPORT = "$ADMIN_NOVEL_IMPORT_BASE/{workId}"
    fun adminNovelImport(workId: Long) = "$ADMIN_NOVEL_IMPORT_BASE/$workId"

    const val ADMIN_JIKAN = "admin/jikan"

    private const val RECOMMEND_BASE = "recommend"
    const val RECOMMEND = "$RECOMMEND_BASE/{workId}"
    fun recommend(workId: Long) = "$RECOMMEND_BASE/$workId"
}

/**
 * The bottom bar's tabs.
 *
 * Admin is in the list but shown only when the server says the user has the
 * capability — §8's rule, applied to navigation: the tab is drawn from the
 * flag, and every screen behind it is refused server-side regardless.
 */
enum class TopLevelDestination(
    val route: String,
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val icon: ImageVector,
    val adminOnly: Boolean = false,
) {
    HOME(Routes.HOME, R.string.nav_home, Icons.Filled.Home, Icons.Outlined.Home),
    DISCOVER(Routes.DISCOVER, R.string.nav_discover, Icons.Filled.Search, Icons.Outlined.Search),
    LIBRARY(Routes.LIBRARY, R.string.nav_library, Icons.Filled.VideoLibrary, Icons.Outlined.VideoLibrary),
    ROOMS(Routes.ROOMS, R.string.nav_rooms, Icons.Filled.Groups, Icons.Outlined.Groups),
    PROFILE(Routes.PROFILE, R.string.nav_profile, Icons.Filled.Person, Icons.Outlined.Person),
    ADMIN(Routes.ADMIN, R.string.nav_admin, Icons.Filled.AdminPanelSettings, Icons.Outlined.AdminPanelSettings, adminOnly = true),
    ;

    companion object {
        /**
         * @param canManage whether this account holds either the admin or the
         *   moderator role. A moderator reaches a smaller panel, not none.
         */
        fun visible(canManage: Boolean): List<TopLevelDestination> =
            entries.filter { !it.adminOnly || canManage }
    }
}
