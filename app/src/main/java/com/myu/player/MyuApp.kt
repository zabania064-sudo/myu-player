package com.myu.player

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * App entry point: installs the crash trap and records how the
 * previous process died, so "the app randomly closes" stops being a
 * mystery — a Java crash leaves a stack trace, a ColorOS background
 * kill leaves an ApplicationExitInfo reason (LOW_MEMORY / SIGNALED /
 * EXIT_SELF…), and the two are distinguishable in one log file.
 */
class MyuApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        CrashLog.recordLastExit(this)
    }
}

object CrashLog {
    private const val MAX_BYTES = 256 * 1024L
    private val lock = Any()
    @Volatile private var resolvedFile: File? = null

    /**
     * The crash log lives where Grimm can find it: /sdcard/muse/
     * first (his exchange folder), then the app's external files dir
     * (/sdcard/Android/data/com.myu.player/files/), then internal
     * storage. First writable candidate wins.
     */
    fun file(context: Context): File {
        resolvedFile?.let { return it }
        val candidates = mutableListOf<File>()
        candidates += File("/sdcard/muse/music-player-crash.log")
        try {
            context.getExternalFilesDir(null)?.let { candidates += File(it, "crash-log.txt") }
        } catch (e: Exception) {
        }
        candidates += File(context.filesDir, "crash-log.txt")
        for (c in candidates) {
            try {
                c.parentFile?.mkdirs()
                if (!c.exists()) c.createNewFile()
                if (c.canWrite()) {
                    resolvedFile = c
                    return c
                }
            } catch (e: Exception) {
                // try the next candidate
            }
        }
        return candidates.last()
    }

    private fun stamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

    private fun version(context: Context): String = try {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }

    private fun append(context: Context, text: String) {
        synchronized(lock) {
            try {
                val f = file(context)
                if (f.length() > MAX_BYTES) {
                    // keep the tail — the newest entries are the useful ones
                    val tail = f.readText().takeLast(64 * 1024)
                    f.writeText(tail)
                }
                f.appendText(text)
            } catch (e: Exception) {
                // the crash log must never be the thing that crashes
            }
        }
    }

    /** Trap uncaught exceptions: log, then let the system handler run. */
    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val sw = StringWriter()
                error.printStackTrace(PrintWriter(sw))
                append(
                    appContext,
                    "\n=== CRASH ${stamp()} · v${version(appContext)} · thread=${thread.name} ===\n$sw\n"
                )
            } catch (e: Exception) {
            }
            if (previous != null && previous !is CrashLog) {
                previous.uncaughtException(thread, error)
            } else {
                // no system handler to delegate to — die the normal way
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
    }

    /**
     * On launch, ask Android how the PREVIOUS process ended
     * (ApplicationExitInfo, API 30+) and append it if it's newer than
     * the last one recorded. REASON_CRASH here + a CRASH entry above
     * = our bug; LOW_MEMORY / SIGNALED with no crash entry = the OS
     * (ColorOS) killed us — different fix, and now provable.
     */
    fun recordLastExit(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        try {
            val am = context.getSystemService(ActivityManager::class.java) ?: return
            val reasons = am.getHistoricalProcessExitReasons(context.packageName, 0, 1)
            val info = reasons.firstOrNull() ?: return
            val prefs = context.getSharedPreferences("crashlog", Context.MODE_PRIVATE)
            if (info.timestamp <= prefs.getLong("last_exit_ts", 0L)) return
            prefs.edit().putLong("last_exit_ts", info.timestamp).apply()
            val when_ = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(Date(info.timestamp))
            append(
                context,
                "\n--- LAST EXIT $when_ · reason=${reasonName(info.reason)} (${info.reason})" +
                    " · status=${info.status} · desc=${info.description ?: ""} ---\n"
            )
        } catch (e: Exception) {
        }
    }

    private fun reasonName(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
        ApplicationExitInfo.REASON_CRASH -> "CRASH"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
        ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        ApplicationExitInfo.REASON_OTHER -> "OTHER"
        else -> "UNKNOWN"
    }
}
