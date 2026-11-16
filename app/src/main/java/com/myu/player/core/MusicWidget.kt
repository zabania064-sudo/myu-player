package com.myu.player.core

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.widget.RemoteViews
import com.myu.player.MainActivity
import com.myu.player.R
import kotlin.math.floor

/**
 * Home-screen widget, styled after Grimm's preferred reference: a wide
 * frosted translucent dark card, a small music-note badge at the top
 * left, the cover on the left, title/artist on the right, and a controls
 * row (prev / play-pause / next / favorite heart).
 *
 * The cover follows the app's Disc⇄Box option (the "ui/box_mode" pref
 * Now Playing has used since v0.3.2), defaulting to Box: Box = square
 * with rounded corners; Disc = a circular disc with a dark vinyl ring.
 * Android widgets cannot rotate continuously, so the disc is a static
 * circular cover — no fake rotation.
 *
 * Optional lyric line ("widget/show_lyrics", default OFF): one line of
 * the track's embedded lyrics under the artist, chosen by progress
 * estimate — the lyrics are unsynced text, so the line index is
 * floor((position / duration) * lineCount), clamped.
 */
class MusicWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) manager.updateAppWidget(id, buildViews(context))
    }

    companion object {
        const val EXTRA_OPEN_NOW_PLAYING = "open_now_playing"

        /** Widget bitmaps cross a Binder parcel — keep them small. */
        private const val COVER_PX = 288

        fun widgetLyricsOn(context: Context): Boolean =
            context.getSharedPreferences("widget", Context.MODE_PRIVATE)
                .getBoolean("show_lyrics", false)

        fun buildViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_music)
            val track = PlayerState.current
            views.setTextViewText(R.id.widget_title, track?.title ?: "Music")
            views.setTextViewText(R.id.widget_artist, track?.artist ?: "built by Myu")
            views.setImageViewResource(
                R.id.widget_playpause,
                if (PlayerState.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            )
            // Cover style follows ui/box_mode (same pref as Now Playing),
            // read fresh on every build so flipping the in-app option
            // flips the widget on its next refresh. Default: Box.
            val boxMode = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
                .getBoolean("box_mode", true)
            val cover = track?.let { coverBitmap(it, boxMode) }
            if (cover != null) {
                views.setImageViewBitmap(R.id.widget_cover, cover)
            } else {
                views.setImageViewResource(R.id.widget_cover, R.drawable.ic_music)
            }
            // Favorite heart reflects the real favorite state.
            val isFav = track != null &&
                PlaylistStore(context).favorites().contains(track.path)
            views.setImageViewResource(
                R.id.widget_fav,
                if (isFav) R.drawable.ic_heart else R.drawable.ic_heart_border
            )
            // Lyric line — only when the toggle is on and the track has
            // embedded lyrics. No lyrics: no line, no placeholder.
            val lyric = if (track != null && widgetLyricsOn(context)) lyricLine(track) else null
            if (lyric != null) {
                views.setViewVisibility(R.id.widget_lyric, View.VISIBLE)
                views.setTextViewText(R.id.widget_lyric, lyric)
            } else {
                views.setViewVisibility(R.id.widget_lyric, View.GONE)
            }
            fun svc(code: Int, action: String, path: String? = null): PendingIntent {
                val intent = Intent(context, PlaybackService::class.java).setAction(action)
                if (path != null) intent.putExtra(PlaybackService.EXTRA_PATH, path)
                return PendingIntent.getService(
                    context, code, intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            }
            views.setOnClickPendingIntent(R.id.widget_prev, svc(11, PlaybackService.ACTION_PREV))
            views.setOnClickPendingIntent(R.id.widget_playpause, svc(12, PlaybackService.ACTION_TOGGLE))
            views.setOnClickPendingIntent(R.id.widget_next, svc(13, PlaybackService.ACTION_NEXT))
            views.setOnClickPendingIntent(
                R.id.widget_fav,
                svc(14, PlaybackService.ACTION_TOGGLE_FAVORITE, track?.path)
            )
            // Card body opens the app — Now Playing when something is
            // loaded (MainActivity decides via PlayerState).
            val open = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java)
                    .putExtra(EXTRA_OPEN_NOW_PLAYING, true),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widget_root, open)
            views.setOnClickPendingIntent(R.id.widget_cover, open)
            views.setOnClickPendingIntent(R.id.widget_title, open)
            views.setOnClickPendingIntent(R.id.widget_artist, open)
            return views
        }

        /**
         * The estimated current lyric line: the first non-empty embedded
         * lyrics entry (the same one the Now Playing panel opens on),
         * split into non-empty lines, indexed by playback progress.
         */
        private fun lyricLine(track: Track): String? {
            val entry = Library.embeddedLyrics(track)
                .firstOrNull { it.text.isNotBlank() } ?: return null
            val lines = entry.text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) return null
            val dur = if (PlayerState.durationMs > 0) PlayerState.durationMs else track.durationMs
            if (dur <= 0) return lines.first()
            val frac = (PlayerState.positionMs.toDouble() / dur.toDouble()).coerceIn(0.0, 1.0)
            val idx = floor(frac * lines.size).toInt().coerceIn(0, lines.size - 1)
            return lines[idx]
        }

        /** Embedded cover, decoded sampled, shaped per Disc⇄Box mode. */
        private fun coverBitmap(track: Track, boxMode: Boolean): Bitmap? {
            val bytes = Library.embeddedCover(track) ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxDim / sample > COVER_PX * 2) sample *= 2
            val src = BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return null
            val square = squareCrop(src)
            return if (boxMode) roundedSquare(square) else disc(square)
        }

        /** Center-crop to a square and scale to COVER_PX. */
        private fun squareCrop(src: Bitmap): Bitmap {
            val side = minOf(src.width, src.height)
            val cropped = Bitmap.createBitmap(
                src, (src.width - side) / 2, (src.height - side) / 2, side, side
            )
            return if (cropped.width == COVER_PX) {
                cropped
            } else {
                Bitmap.createScaledBitmap(cropped, COVER_PX, COVER_PX, true)
            }
        }

        /** Box mode: square with rounded corners (transparent outside). */
        private fun roundedSquare(square: Bitmap): Bitmap {
            val size = square.width
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val path = Path()
            val r = size * 0.14f
            path.addRoundRect(
                RectF(0f, 0f, size.toFloat(), size.toFloat()), r, r, Path.Direction.CW
            )
            canvas.clipPath(path)
            canvas.drawBitmap(square, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG))
            return out
        }

        /** Disc mode: circular cover, dark vinyl ring, spindle hole. Static. */
        private fun disc(square: Bitmap): Bitmap {
            val size = square.width
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val center = size / 2f
            val path = Path()
            path.addCircle(center, center, center, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(path)
            canvas.drawBitmap(square, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG))
            canvas.restore()
            // dark vinyl ring near the edge
            val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = 0xE60A0A0C.toInt()
                strokeWidth = size * 0.055f
            }
            canvas.drawCircle(center, center, center - ring.strokeWidth / 2f, ring)
            // hairline highlight on the rim
            val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = 0x33FFFFFF
                strokeWidth = 2f
            }
            canvas.drawCircle(center, center, center - 1f, rim)
            // spindle hole
            val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0B0B0E.toInt() }
            canvas.drawCircle(center, center, size * 0.045f, hole)
            return out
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
