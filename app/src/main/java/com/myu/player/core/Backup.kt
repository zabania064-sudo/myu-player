package com.myu.player.core

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File

/**
 * Google Drive backup, v1 style: the user picks a folder once with the
 * system picker (a Drive folder works — Drive is a documents provider),
 * and "Back up now" copies every library file that isn't already there
 * at the same size. Manual, honest, no account plumbing.
 */
object Backup {

    private const val PREFS = "backup"
    private const val KEY_URI = "tree_uri"

    fun savedTree(context: Context): Uri? {
        val s = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_URI, null)
        return s?.let { Uri.parse(it) }
    }

    fun saveTree(context: Context, uri: Uri) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_URI, uri.toString()).apply()
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (e: Exception) {
        }
    }

    data class Result(val copied: Int, val skipped: Int, val failed: Int)

    fun runBackup(context: Context, onProgress: (Int, Int) -> Unit): Result? {
        val uri = savedTree(context) ?: return null
        val tree = DocumentFile.fromTreeUri(context, uri) ?: return null
        var copied = 0
        var skipped = 0
        var failed = 0
        val all = Library.tracks
        all.forEachIndexed { idx, track ->
            val src = File(track.path)
            val existing = tree.findFile(src.name)
            if (existing != null && existing.length() == src.length()) {
                skipped++
            } else {
                try {
                    val dest = existing ?: tree.createFile("audio/mpeg", src.name)
                    if (dest == null) {
                        failed++
                    } else {
                        context.contentResolver.openOutputStream(dest.uri, "wt")?.use { out ->
                            src.inputStream().use { it.copyTo(out) }
                        }
                        copied++
                    }
                } catch (e: Exception) {
                    failed++
                }
            }
            onProgress(idx + 1, all.size)
        }
        return Result(copied, skipped, failed)
    }
}
