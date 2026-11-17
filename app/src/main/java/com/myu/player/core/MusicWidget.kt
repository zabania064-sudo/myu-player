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
 * row (shuffle / prev / play-pause / next / repeat / favorite heart).
 * The shuffle and repeat buttons mirror Now Playing's state language:
 * dim = off, lit = on, and repeat cycles OFF → ALL → ONE.
 *
 * Three layouts share one set of view IDs, picked per widget instance
 * from its current size (AppWidgetManager options). The standard and
 * compact layouts each have a *_nolyric twin used when the lyric row
 * is collapsed, in which the cover + title/artist group centers as a
 * unit (in the shared layouts the text block centers above the
 * controls instead and floats high against the cover — v0.3.8). ALL
 * of them fill
 * their height by construction (weighted spacers / weighted areas —
 * the text block centers, the controls pin or spread along the
 * bottom), so no placement leaves a void: the standard layout is the
 * default for typical 4-wide widgets; tall placements (>= ~168dp
 * high) get a variant with a full-width bottom controls bar; narrow
 * or very short placements get a compact variant with a smaller cover
 * and buttons so nothing clips at the 250x110dp minimum. The six
 * controls share their row's width evenly (weighted) in every
 * variant, and the lyrics chevron is a badge-style overlay in the
 * card's bottom-right corner, out of the row.
 *
 * Breakpoint history (v0.3.7): the old standard threshold (width >=
 * 330dp) sat ABOVE what a full 4-cell widget actually reports on a
 * 360dp-wide screen (~300–325dp once launcher insets are subtracted),
 * and the tall threshold (170dp) sat above a 4x3 slot's ~157dp — so
 * that exact placement fell through to compact, whose wrap_content
 * column merely centered (dead space) around 22–26dp buttons
 * (sardines). The thresholds below are re-derived from the sizes
 * real placements report, and compact now fills vertically too, so
 * even a borderline pick degrades gracefully.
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
 * floor((position / duration) * lineCount), clamped. The chevron in
 * the card's bottom-right corner flips that same pref from the widget
 * itself, and when the track has several lyrics versions a small chip next to
 * the line (JP / Rōmaji / EN) cycles them; the choice persists in
 * "widget/lyrics_lang" and falls back to the first version a track has.
 */
class MusicWidget : AppWidgetProvider() {
    // Provider callbacks run in a BroadcastReceiver: an exception here
    // crashes the whole app process. Building views touches the
    // library, the playlist store, and bitmap decoding — never let
    // any of it throw out of a callback.
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        try {
            for (id in ids) manager.updateAppWidget(id, buildViews(context, id))
        } catch (e: Exception) {
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, id: Int, newOptions: android.os.Bundle
    ) {
        // A resize can cross a layout-variant threshold — rebuild so the
        // widget re-fills its new space immediately.
        try {
            manager.updateAppWidget(id, buildViews(context, id))
        } catch (e: Exception) {
        }
    }

    companion object {
        const val EXTRA_OPEN_NOW_PLAYING = "open_now_playing"

        /** Widget bitmaps cross a Binder parcel — keep them small. */
        private const val COVER_PX = 288

        fun widgetLyricsOn(context: Context): Boolean =
            context.getSharedPreferences("widget", Context.MODE_PRIVATE)
                .getBoolean("show_lyrics", false)

        fun buildViews(context: Context): RemoteViews = buildViews(context, null)

        /**
         * Pick the layout variant for a widget instance's current size.
         * The host reports the size in the widget options (dp); when it
         * is unknown (no id, or a host that reports nothing) the
         * standard layout is the safe default — it fills any height.
         *
         * Thresholds are derived from what typical placements report
         * on a 720x1600 (360dp-wide logical) phone: a 4x2 slot is
         * ~300–330 wide x ~110–150 high, a 4x3 slot ~300–330 x
         * ~155–260. Height decides first: under ~140dp only compact's
         * 72dp cover fits the inner height (v0.4.3: covers grew ~30% —
         * standard/tall 88→112dp, compact 56→72dp — so the standard
         * threshold rose from 128 to 140 to keep the 112dp cover
         * inside the padded card); from ~168dp the tall
         * variant's weighted top area + bottom bar takes over. In
         * between, width >= 280dp is a full-size widget (standard);
         * anything narrower is a genuinely small slot (compact).
         */
        private fun layoutFor(context: Context, appWidgetId: Int?, lyricShown: Boolean): Int {
            val base = baseLayoutFor(context, appWidgetId)
            // Collapsed-lyrics variants (v0.3.8): in the shared standard
            // and compact layouts the text column centers its block in
            // the space above the bottom-pinned controls while the
            // cover centers in the full height, so with the lyric row
            // gone the title/artist block floated ~half a controls row
            // above the cover's center. The *_nolyric layouts center
            // the cover + title/artist group as a unit instead. The
            // tall layout needs no variant: its text column already
            // gravity-centers inside the same weighted row the cover
            // centers in, in both states.
            return when (base) {
                R.layout.widget_music ->
                    if (lyricShown) base else R.layout.widget_music_nolyric
                R.layout.widget_music_compact ->
                    if (lyricShown) base else R.layout.widget_music_compact_nolyric
                else -> base
            }
        }

        private fun baseLayoutFor(context: Context, appWidgetId: Int?): Int {
            if (appWidgetId == null) return R.layout.widget_music
            val opts = try {
                AppWidgetManager.getInstance(context).getAppWidgetOptions(appWidgetId)
            } catch (e: Exception) {
                null
            } ?: return R.layout.widget_music
            val w = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            val h = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
            if (w <= 0 || h <= 0) return R.layout.widget_music
            return when {
                h < 140 -> R.layout.widget_music_compact
                h >= 168 -> R.layout.widget_music_tall
                w >= 280 -> R.layout.widget_music
                else -> R.layout.widget_music_compact
            }
        }

        fun buildViews(context: Context, appWidgetId: Int?): RemoteViews {
            val track = PlayerState.current
            // The lyric state is computed BEFORE the layout is picked:
            // whether the lyric row will show decides between the
            // shared layout and its collapsed variant (see layoutFor).
            val versions = if (track != null) lyricsVersions(track) else emptyList()
            val selected = if (track != null && widgetLyricsOn(context)) {
                selectedLyricsEntry(context, versions)
            } else {
                null
            }
            val lyric = if (track != null && selected != null) lyricLine(track, selected) else null
            val views = RemoteViews(
                context.packageName,
                layoutFor(context, appWidgetId, lyricShown = lyric != null && selected != null)
            )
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
            // Shuffle / repeat mirror Now Playing: dim when off, lit
            // when on; repeat-one gets its own icon, like in the app.
            views.setImageViewResource(
                R.id.widget_shuffle,
                if (PlayerState.shuffle) R.drawable.ic_shuffle_on else R.drawable.ic_shuffle_off
            )
            views.setImageViewResource(
                R.id.widget_repeat,
                when (PlayerState.repeatMode) {
                    RepeatMode.OFF -> R.drawable.ic_repeat_off
                    RepeatMode.ALL -> R.drawable.ic_repeat_on
                    RepeatMode.ONE -> R.drawable.ic_repeat_one
                }
            )
            // Lyric row — only when the toggle is on and the track has
            // embedded lyrics. No lyrics: no row, no placeholder. The
            // version chip rides next to the line when the track has
            // more than one lyrics version; a single-version track
            // shows just the line. (versions/selected/lyric were
            // computed above, before the layout pick.)
            if (lyric != null && selected != null) {
                views.setViewVisibility(R.id.widget_lyric_row, View.VISIBLE)
                views.setTextViewText(R.id.widget_lyric, lyric)
                if (versions.size >= 2) {
                    views.setViewVisibility(R.id.widget_lyric_chip, View.VISIBLE)
                    views.setTextViewText(R.id.widget_lyric_chip, lyricsChipLabel(selected))
                } else {
                    views.setViewVisibility(R.id.widget_lyric_chip, View.GONE)
                }
            } else {
                views.setViewVisibility(R.id.widget_lyric_row, View.GONE)
            }
            // Expand/collapse chevron, a badge-style overlay in the
            // card's bottom-right corner: ▾ while the lyrics section
            // is off, ▴ while it is on. It drives the same
            // "widget/show_lyrics" pref as Settings.
            views.setTextViewText(
                R.id.widget_lyrics_toggle,
                if (widgetLyricsOn(context)) "▴" else "▾"
            )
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
            views.setOnClickPendingIntent(R.id.widget_shuffle, svc(15, PlaybackService.ACTION_TOGGLE_SHUFFLE))
            views.setOnClickPendingIntent(R.id.widget_repeat, svc(16, PlaybackService.ACTION_CYCLE_REPEAT))
            views.setOnClickPendingIntent(R.id.widget_lyric_chip, svc(17, PlaybackService.ACTION_CYCLE_WIDGET_LYRICS))
            views.setOnClickPendingIntent(R.id.widget_lyrics_toggle, svc(18, PlaybackService.ACTION_TOGGLE_WIDGET_LYRICS))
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

        /** The track's embedded lyrics versions that actually have text. */
        fun lyricsVersions(track: Track): List<Id3.Lyrics> =
            Library.embeddedLyrics(track).filter { it.text.isNotBlank() }

        /**
         * Short chip label for a lyrics version — the same distinctions
         * as the in-player lyrics switch (lyricsLabel), compressed:
         * JP / Rōmaji / EN.
         */
        fun lyricsChipLabel(l: Id3.Lyrics): String {
            val d = l.desc.trim()
            return when {
                d.equals("Romaji", ignoreCase = true) ||
                    d.equals("Rōmaji", ignoreCase = true) -> "Rōmaji"
                l.lang.startsWith("jpn") || l.lang.startsWith("ja") -> "JP"
                l.lang.startsWith("eng") || l.lang.startsWith("en") -> "EN"
                d.isNotBlank() -> d
                l.lang.isNotBlank() -> l.lang.uppercase()
                else -> "Lyrics"
            }
        }

        /**
         * The version the widget shows: the persisted "widget/
         * lyrics_lang" choice when the current track has that version,
         * otherwise the track's first available version.
         */
        fun selectedLyricsEntry(context: Context, versions: List<Id3.Lyrics>): Id3.Lyrics? {
            if (versions.isEmpty()) return null
            val want = context.getSharedPreferences("widget", Context.MODE_PRIVATE)
                .getString("lyrics_lang", null) ?: return versions.first()
            return versions.firstOrNull { lyricsChipLabel(it) == want } ?: versions.first()
        }

        /**
         * The estimated current lyric line from the SELECTED version:
         * its non-empty lines, indexed by playback progress.
         */
        private fun lyricLine(track: Track, entry: Id3.Lyrics): String? {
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
                // Per-id builds: each placed widget may sit at a
                // different size and need a different layout variant.
                for (id in ids) manager.updateAppWidget(id, buildViews(context, id))
            } catch (e: Exception) {
                // no widget placed yet — fine
            }
        }
    }
}
