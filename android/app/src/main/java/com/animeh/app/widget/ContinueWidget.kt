package com.animeh.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.widget.RemoteViews
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Scale
import com.animeh.app.MainActivity
import com.animeh.app.R
import com.animeh.app.data.local.dao.ProgressDao
import com.animeh.app.domain.KIND_ANIME
import com.animeh.app.domain.KIND_MANGA
import com.animeh.app.domain.KIND_NOVEL
import com.animeh.app.player.ui.PlayerActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * "Kaldığın yerden devam et" on the home screen.
 *
 * Drawn from the phone's own progress table, so it is right offline and says
 * the same thing the app's own rail would. An anime opens straight into the
 * player; a manga or a novel opens its page, where "Devam et" is the first
 * button.
 */
@AndroidEntryPoint
class ContinueWidget : AppWidgetProvider() {

    @Inject lateinit var progressDao: ProgressDao

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()

        scope.launch {
            try {
                val views = build(context)
                ids.forEach { manager.updateAppWidget(it, views) }
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun build(context: Context): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_continue)
        val row = runCatching { progressDao.continueWatching(1).firstOrNull() }.getOrNull()

        if (row == null) {
            views.setTextViewText(R.id.widget_title, context.getString(R.string.widget_empty_title))
            views.setTextViewText(R.id.widget_subtitle, context.getString(R.string.widget_empty_body))
            views.setProgressBar(R.id.widget_progress, 100, 0, false)
            views.setImageViewResource(R.id.widget_poster, R.mipmap.ic_launcher)
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            views.setOnClickPendingIntent(R.id.widget_root, open)
            return views
        }

        val kind = row.workKind.ifBlank { KIND_ANIME }
        views.setTextViewText(R.id.widget_title, row.workTitle)
        views.setTextViewText(
            R.id.widget_subtitle,
            when (kind) {
                KIND_MANGA, KIND_NOVEL -> "Bölüm ${row.episodeNumber}"
                else -> "${row.seasonNumber}. Sezon · ${row.episodeNumber}. Bölüm"
            },
        )
        val percent = if (row.durationSeconds > 0) (row.positionSeconds * 100 / row.durationSeconds).coerceIn(0, 100) else 0
        views.setProgressBar(R.id.widget_progress, 100, percent, false)

        poster(context, row.posterUrl.ifBlank { row.thumbnailUrl })?.let { views.setImageViewBitmap(R.id.widget_poster, it) }
            ?: views.setImageViewResource(R.id.widget_poster, R.mipmap.ic_launcher)

        val intent = if (kind == KIND_ANIME) {
            PlayerActivity.intent(context, row.episodeId)
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse("animeh://anime/${row.workId}"), context, MainActivity::class.java)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        val open = PendingIntent.getActivity(
            context, row.episodeId.toInt(), intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        views.setOnClickPendingIntent(R.id.widget_root, open)
        views.setOnClickPendingIntent(R.id.widget_button, open)

        return views
    }

    /** A small software bitmap: a widget's pictures cross processes. */
    private suspend fun poster(context: Context, url: String): Bitmap? {
        if (url.isBlank()) return null
        val result = context.imageLoader.execute(
            ImageRequest.Builder(context)
                .data(url)
                .size(192, 288)
                .scale(Scale.FILL)
                .allowHardware(false)
                .build()
        )
        return ((result as? SuccessResult)?.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
    }

    companion object {
        private var lastRequest = 0L

        /**
         * Redraw every placed widget. Cheap to call often: at most once a
         * minute actually does anything.
         */
        fun requestUpdate(context: Context, force: Boolean = false) {
            val now = SystemClock.elapsedRealtime()
            if (!force && now - lastRequest < 60_000L) return
            lastRequest = now

            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, ContinueWidget::class.java))
            if (ids.isEmpty()) return

            context.sendBroadcast(
                Intent(context, ContinueWidget::class.java)
                    .setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            )
        }
    }
}
