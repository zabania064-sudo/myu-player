package com.myu.player.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.myu.player.core.Library
import com.myu.player.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

object CoverCache {
    private val cache = ConcurrentHashMap<String, Bitmap>()
    private val missing = ConcurrentHashMap<String, Boolean>()

    fun get(path: String): Bitmap? = cache[path]
    fun isMissing(path: String): Boolean = missing.containsKey(path)

    suspend fun load(track: Track): Bitmap? {
        cache[track.path]?.let { return it }
        if (missing.containsKey(track.path)) return null
        val bmp = withContext(Dispatchers.IO) {
            val bytes = Library.embeddedCover(track) ?: return@withContext null
            try {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            } catch (e: Exception) {
                null
            }
        }
        if (bmp != null) cache[track.path] = bmp else missing[track.path] = true
        return bmp
    }

    fun invalidate(path: String) {
        cache.remove(path)
        missing.remove(path)
    }
}

@Composable
fun CoverImage(track: Track, size: Dp, modifier: Modifier = Modifier) {
    var bmp by remember(track.path) { mutableStateOf(CoverCache.get(track.path)) }
    LaunchedEffect(track.path) {
        if (bmp == null) bmp = CoverCache.load(track)
    }
    if (bmp != null) {
        Image(
            bitmap = bmp!!.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.size(size)
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .background(Color(0xFF26262B)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.MusicNote, contentDescription = null, tint = Color.Gray)
        }
    }
}

fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
