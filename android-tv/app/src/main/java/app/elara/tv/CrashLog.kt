package app.elara.tv

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Keeps the last crash in a small file, so the reason can be read in Settings > About without any
 * computer: if the app ever jumps back to the start by itself, this says why.
 */
object CrashLog {
    private lateinit var file: File

    fun install(ctx: Context) {
        file = File(ctx.filesDir, "last-crash.txt")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = java.io.StringWriter()
                e.printStackTrace(java.io.PrintWriter(sw))
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                file.writeText("$stamp  thread=${t.name}\n$sw")
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(t, e)
        }
    }

    /** The first lines of the last crash, or null if there is none. */
    fun last(lines: Int = 9): String? =
        try {
            if (::file.isInitialized && file.exists()) file.readLines().take(lines).joinToString("\n") else null
        } catch (_: Exception) {
            null
        }

    fun clear() {
        try { if (::file.isInitialized) file.delete() } catch (_: Exception) {}
    }
}
