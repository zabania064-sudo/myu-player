package com.myu.player.core

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.widget.RemoteViews
import com.myu.player.MainActivity
import com.myu.player.R

/**
 * Home-screen widget, styled after Grimm's reference: dark glass card,
 * cover on the left, title/artist, prev / play-pause / next. Buttons fire
 * service intents; refresh() is called by the service on every state change.
 */
class MusicWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) manager.updateAppWidget(id, buildViews(context))
    }

    companion object {
        fun buildViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_music)
            val track = PlayerState.current
            views.setTextViewText(R.id.widget_title, track?.title ?: "Music")
            views.setTextViewText(R.id.widget_artist, track?.artist ?: "built by Myu")
            views.setImageViewResource(
                R.id.widget_playpause,
                if (PlayerState.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            )
            val cover = track?.let { Library.embeddedCover(it) }
            if (cover != null) {
                BitmapFactory.decodeByteArray(cover, 0, cover.size)?.let {
                    views.setImageViewBitmap(R.id.widget_cover, it)
                }
            } else {
                views.setImageViewResource(R.id.widget_cover, R.drawable.ic_music)
            }
            fun svc(code: Int, action: String): PendingIntent {
                val intent = Intent(context, PlaybackService::class.java).setAction(action)
                return PendingIntent.getService(
                    context, code, intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            }
            views.setOnClickPendingIntent(R.id.widget_prev, svc(11, PlaybackService.ACTION_PREV))
            views.setOnClickPendingIntent(R.id.widget_playpause, svc(12, PlaybackService.ACTION_TOGGLE))
            views.setOnClickPendingIntent(R.id.widget_next, svc(13, PlaybackService.ACTION_NEXT))
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widget_title, open)
            return views
        }

        fun refresh(context: Context) {
            try {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(ComponentName(context, MusicWidget::class.java))
                if (ids.isNotEmpty()) {
                    val views = buildViews(context)
                    for (id in ids) manager.updateAppWidget(id, views)
                }
            } catch (e: Exception) {
                // no widget placed yet — fine
            }
        }
    }
}
