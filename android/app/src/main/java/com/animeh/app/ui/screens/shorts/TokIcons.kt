package com.animeh.app.ui.screens.shorts

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * AnimehTok's own icon set, drawn from SVG path data on a 24×24 grid.
 *
 * The feed used to borrow Material's icons, which are drawn for toolbars:
 * thin, square-cornered and made to sit on a flat colour. Over a moving video
 * they read as small and stuck-on. These are heavier and rounder, the rail
 * ones solid so they hold up over any picture, and every one is the same
 * family — one stroke weight, one corner radius, one optical size.
 *
 * Each path string is ordinary SVG `d` syntax, so an icon can be checked by
 * pasting it into any SVG viewer with `viewBox="0 0 24 24"`.
 */
object TokIcons {

    /** Solid heart — the like button, and the double-tap burst. */
    val Heart: ImageVector = icon(
        "TokHeart",
        fill = listOf(
            "M12 20.7c-.32 0-.63-.11-.88-.32C5.9 16.06 2.4 12.92 2.4 8.95 2.4 5.98 4.73 3.6 7.62 3.6c1.75 0 3.37.88 4.38 2.28 1.01-1.4 2.63-2.28 4.38-2.28 2.89 0 5.22 2.38 5.22 5.35 0 3.97-3.5 7.11-8.72 11.43-.25.21-.56.32-.88.32z",
        ),
    )

    /** The same heart, open — a comment's like before it is pressed. */
    val HeartOutline: ImageVector = icon(
        "TokHeartOutline",
        stroke = listOf(
            "M12 19.5C6.9 15.3 3.6 12.4 3.6 8.95 3.6 6.65 5.4 4.8 7.62 4.8c1.7 0 3.18 1.08 3.78 2.6.2.5.9.5 1.1 0 .6-1.52 2.08-2.6 3.78-2.6 2.22 0 4.02 1.85 4.02 4.15 0 3.45-3.3 6.35-8.4 10.55z",
        ),
    )

    /** A speech bubble with three dots cut out of it. */
    val Comment: ImageVector = icon(
        "TokComment",
        fill = listOf(
            "M12 3.1c-5.25 0-9.5 3.58-9.5 8 0 2.29 1.14 4.35 2.97 5.81-.2 1.3-.82 2.5-1.78 3.47-.25.25-.07.68.29.67 2.02-.07 3.8-.79 5.08-1.73.94.24 1.93.36 2.94.36 5.25 0 9.5-3.58 9.5-8.08S17.25 3.1 12 3.1z" +
                "M7.6 9.8a1.3 1.3 0 1 0 0 2.6 1.3 1.3 0 1 0 0-2.6z" +
                "M12 9.8a1.3 1.3 0 1 0 0 2.6 1.3 1.3 0 1 0 0-2.6z" +
                "M16.4 9.8a1.3 1.3 0 1 0 0 2.6 1.3 1.3 0 1 0 0-2.6z",
        ),
        evenOdd = true,
    )

    /** Solid ribbon — saved or not is told by its colour. */
    val Bookmark: ImageVector = icon(
        "TokBookmark",
        fill = listOf(
            "M6.6 2.8h10.8c1 0 1.8.8 1.8 1.8v15.9c0 .66-.74 1.04-1.27.66L12 17.05l-5.93 4.11c-.53.38-1.27 0-1.27-.66V4.6c0-1 .8-1.8 1.8-1.8z",
        ),
    )

    /** A curved arrow leaving to the right. */
    val Share: ImageVector = icon(
        "TokShare",
        fill = listOf(
            "M13.6 4.3c0-.67.81-1.01 1.28-.54l7 6.98c.3.3.3.78 0 1.08l-7 6.98c-.47.47-1.28.13-1.28-.54v-3.37c-4.6-.08-7.85 1.25-10.33 4.55-.3.4-.93.12-.85-.37.9-5.5 4.28-9.55 11.18-10.27V4.3z",
        ),
    )

    /** A pair of quavers. */
    val Music: ImageVector = icon(
        "TokMusic",
        fill = listOf(
            "M19.2 3.4v11.4a3.2 3.2 0 1 1-1.8-2.88V7.3l-7.8 1.73v7.77a3.2 3.2 0 1 1-1.8-2.88V6.75c0-.42.29-.78.7-.87l9.5-2.1c.6-.13 1.2.33 1.2.95z",
        ),
    )

    /** Rounded play triangle — shown over a paused video. */
    val Play: ImageVector = icon(
        "TokPlay",
        fill = listOf(
            "M8 5.2v13.6c0 .82.9 1.32 1.6.88l10.75-6.8c.65-.41.65-1.35 0-1.76L9.6 4.32C8.9 3.88 8 4.38 8 5.2z",
        ),
    )

    /** A bold plus — the follow badge under an avatar. */
    val Plus: ImageVector = icon("TokPlus", stroke = listOf("M12 5.5v13", "M5.5 12h13"), width = 3.2f)

    val Back: ImageVector = icon("TokBack", stroke = listOf("M15.2 4.6L7.8 12l7.4 7.4"), width = 2.4f)

    val Close: ImageVector = icon("TokClose", stroke = listOf("M6.2 6.2l11.6 11.6", "M17.8 6.2L6.2 17.8"), width = 2.4f)

    val Search: ImageVector = icon(
        "TokSearch",
        stroke = listOf("M10.6 4a6.6 6.6 0 1 1 0 13.2 6.6 6.6 0 0 1 0-13.2z", "M15.6 15.6L20.2 20.2"),
        width = 2.3f,
    )

    /** A rounded square with a plus — "make a video". */
    val Create: ImageVector = icon(
        "TokCreate",
        stroke = listOf(
            "M7.2 3.6h9.6a3.6 3.6 0 0 1 3.6 3.6v9.6a3.6 3.6 0 0 1-3.6 3.6H7.2a3.6 3.6 0 0 1-3.6-3.6V7.2a3.6 3.6 0 0 1 3.6-3.6z",
            "M12 8.2v7.6",
            "M8.2 12h7.6",
        ),
        width = 2.1f,
    )

    val Bell: ImageVector = icon(
        "TokBell",
        stroke = listOf(
            "M6.2 16.6V11a5.8 5.8 0 0 1 11.6 0v5.6l1.6 1.6H4.6l1.6-1.6z",
            "M10 20.6a2 2 0 0 0 4 0",
        ),
        width = 2f,
    )

    val Send: ImageVector = icon(
        "TokSend",
        fill = listOf(
            "M3.5 20.3l17.3-7.4a1 1 0 0 0 0-1.83L3.5 3.7a.7.7 0 0 0-.96.8L4.1 10.6l8.4 1.4-8.4 1.4-1.56 6.1a.7.7 0 0 0 .96.8z",
        ),
    )

    val Trash: ImageVector = icon(
        "TokTrash",
        stroke = listOf(
            "M4.2 6.6h15.6",
            "M9.6 6.6V4.8c0-.66.54-1.2 1.2-1.2h2.4c.66 0 1.2.54 1.2 1.2v1.8",
            "M6.2 6.6l.85 12.5c.07 1.04.94 1.9 1.99 1.9h5.92c1.05 0 1.92-.86 1.99-1.9l.85-12.5",
            "M10.1 10.6v6",
            "M13.9 10.6v6",
        ),
        width = 1.9f,
    )

    val Hashtag: ImageVector = icon(
        "TokHashtag",
        stroke = listOf("M9.7 3.6L7.7 20.4", "M16.3 3.6l-2 16.8", "M4.4 9h16", "M3.6 15h16"),
        width = 2f,
    )

    val Edit: ImageVector = icon(
        "TokEdit",
        stroke = listOf("M4.2 19.8h3.9L19 8.9a2.76 2.76 0 0 0-3.9-3.9L4.2 15.9v3.9z", "M13.6 6.5l3.9 3.9"),
        width = 1.9f,
    )

    val Link: ImageVector = icon(
        "TokLink",
        stroke = listOf(
            "M10.2 13.8a4.3 4.3 0 0 0 6.08 0l2.9-2.9a4.3 4.3 0 0 0-6.08-6.08l-.95.95",
            "M13.8 10.2a4.3 4.3 0 0 0-6.08 0l-2.9 2.9a4.3 4.3 0 0 0 6.08 6.08l.95-.95",
        ),
        width = 1.9f,
    )

    val EyeOff: ImageVector = icon(
        "TokEyeOff",
        stroke = listOf(
            "M3.4 3.4l17.2 17.2",
            "M10.4 5.2c.52-.08 1.05-.12 1.6-.12 4.9 0 8.3 4.3 9.3 6.92-.5 1.3-1.4 2.7-2.6 3.9",
            "M6.6 6.7C4.6 8 3.3 10 2.7 12c1 2.62 4.4 6.92 9.3 6.92 1.65 0 3.13-.47 4.4-1.2",
            "M9.9 9.9a3 3 0 0 0 4.2 4.2",
        ),
        width = 1.9f,
    )

    /** A video tile with a play mark — "videos", "my videos". */
    val Videos: ImageVector = icon(
        "TokVideos",
        stroke = listOf("M6.6 5h10.8A2.6 2.6 0 0 1 20 7.6v8.8a2.6 2.6 0 0 1-2.6 2.6H6.6A2.6 2.6 0 0 1 4 16.4V7.6A2.6 2.6 0 0 1 6.6 5z"),
        fill = listOf("M10.4 9.3v5.4c0 .4.44.64.78.42l4.1-2.7a.5.5 0 0 0 0-.84l-4.1-2.7a.5.5 0 0 0-.78.42z"),
        width = 1.9f,
    )

    /** A clapperboard — choosing or editing a clip. */
    val Clapper: ImageVector = icon(
        "TokClapper",
        stroke = listOf(
            "M4 9.6h16v8.2A2.2 2.2 0 0 1 17.8 20H6.2A2.2 2.2 0 0 1 4 17.8V9.6z",
            "M4.3 9.4l-.5-2.5a1.6 1.6 0 0 1 1.26-1.88l11.6-2.3a1.6 1.6 0 0 1 1.88 1.26l.5 2.5L4.3 9.4z",
            "M8.6 4.4l2.1 3.3",
            "M13.2 3.5l2.1 3.3",
        ),
        width = 1.8f,
    )

    val Alert: ImageVector = icon(
        "TokAlert",
        stroke = listOf("M12 3.2a8.8 8.8 0 1 1 0 17.6 8.8 8.8 0 0 1 0-17.6z", "M12 7.6v5.4", "M12 16.4v.01"),
        width = 2.1f,
    )

    /** Bottom bar: home, outlined and filled. */
    val Home: ImageVector = icon(
        "TokHome",
        stroke = listOf("M4 10.4L12 4l8 6.4V19a1.2 1.2 0 0 1-1.2 1.2h-4.3v-5.6h-5v5.6H5.2A1.2 1.2 0 0 1 4 19z"),
        width = 2f,
    )

    val HomeFilled: ImageVector = icon(
        "TokHomeFilled",
        fill = listOf("M3.2 10.1L12 3l8.8 7.1V19a2 2 0 0 1-2 2h-4.6v-6.2H9.8V21H5.2a2 2 0 0 1-2-2z"),
    )

    /** Bottom bar: two people. */
    val Friends: ImageVector = icon(
        "TokFriends",
        stroke = listOf(
            "M9 11.2a3.4 3.4 0 1 0 0-6.8 3.4 3.4 0 0 0 0 6.8z",
            "M2.8 19.6c.6-3.2 3.1-5.2 6.2-5.2s5.6 2 6.2 5.2",
            "M15.6 4.6a3.2 3.2 0 0 1 0 6.2",
            "M17.4 14.6c2 .6 3.4 2.4 3.8 5",
        ),
        width = 2f,
    )

    /** Bottom bar: the inbox, a speech box. */
    val Inbox: ImageVector = icon(
        "TokInbox",
        stroke = listOf(
            "M5 4.5h14a1.5 1.5 0 0 1 1.5 1.5v9.5a1.5 1.5 0 0 1-1.5 1.5h-7.2L7.5 20v-3H5a1.5 1.5 0 0 1-1.5-1.5V6A1.5 1.5 0 0 1 5 4.5z",
        ),
        width = 2f,
    )

    /** Bottom bar: the profile. */
    val Profile: ImageVector = icon(
        "TokProfile",
        stroke = listOf(
            "M12 11.6a3.8 3.8 0 1 0 0-7.6 3.8 3.8 0 0 0 0 7.6z",
            "M4.6 20.2c.8-3.8 3.7-6 7.4-6s6.6 2.2 7.4 6",
        ),
        width = 2f,
    )

    /** Save to the device: an arrow into a tray. */
    val Download: ImageVector = icon(
        "TokDownload",
        stroke = listOf("M12 4v10.5", "M7.6 10.4L12 14.8l4.4-4.4", "M5 18.6h14"),
        width = 2.2f,
    )

    /** Repost: two arrows chasing each other. */
    val Repost: ImageVector = icon(
        "TokRepost",
        stroke = listOf(
            "M6 9.5V8a2.5 2.5 0 0 1 2.5-2.5h9", "M15 3l2.5 2.5L15 8",
            "M18 14.5V16a2.5 2.5 0 0 1-2.5 2.5h-9", "M9 21l-2.5-2.5L9 16",
        ),
        width = 2.2f,
    )

    /** Builds one icon from SVG path strings. */
    private fun icon(
        name: String,
        fill: List<String> = emptyList(),
        stroke: List<String> = emptyList(),
        width: Float = 2f,
        evenOdd: Boolean = false,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        // The colour is irrelevant: Icon tints the whole vector.
        fill.forEach { data ->
            addPath(
                pathData = addPathNodes(data),
                pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
                fill = SolidColor(Color.White),
            )
        }
        stroke.forEach { data ->
            addPath(
                pathData = addPathNodes(data),
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()
}

/**
 * An icon with a soft shadow under it, for drawing straight onto video.
 *
 * Two copies, the lower one dark and nudged down: a white glyph over a white
 * frame of the video disappears, and this is what keeps it visible without
 * putting a disc behind every button.
 */
@Composable
fun TokShadowIcon(
    icon: ImageVector,
    contentDescription: String?,
    tint: Color,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        Icon(
            icon,
            contentDescription = null,
            tint = Color.Black.copy(alpha = 0.28f),
            modifier = Modifier.size(size).offset(y = 1.dp),
        )
        Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(size))
    }
}
